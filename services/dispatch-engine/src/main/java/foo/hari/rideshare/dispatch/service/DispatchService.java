package foo.hari.rideshare.dispatch.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.dispatch.dto.RideCancelledEvent;
import foo.hari.rideshare.dispatch.dto.RideDeclinedEvent;
import foo.hari.rideshare.dispatch.dto.RideDispatchEvent;
import foo.hari.rideshare.dispatch.dto.RideExpiredEvent;
import foo.hari.rideshare.dispatch.dto.RideRequestedEvent;
import foo.hari.rideshare.dispatch.entity.DispatchStatus;
import foo.hari.rideshare.dispatch.entity.RideDispatch;
import foo.hari.rideshare.dispatch.repository.DriverLocationQueryRepository;
import foo.hari.rideshare.dispatch.repository.RideDispatchRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;

@Service
@Slf4j
public class DispatchService {

    /** Sent by driver-service when the driver was already on another ride, rather than saying no. */
    private static final String DRIVER_BUSY = "DRIVER_BUSY";

    @Autowired
    private RideDispatchRepository rideDispatchRepository;

    @Autowired
    private DriverLocationQueryRepository driverLocationQueryRepository;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${app.kafka.topics.ride-dispatch}")
    private String rideDispatchTopic;

    @Value("${app.kafka.events.ride-dispatch.type}")
    private String rideDispatchEventType;

    @Value("${app.kafka.events.ride-dispatch.version}")
    private String rideDispatchEventVersion;

    @Value("${app.kafka.topics.ride-expired}")
    private String rideExpiredTopic;

    @Value("${app.kafka.events.ride-expired.type}")
    private String rideExpiredEventType;

    @Value("${app.kafka.events.ride-expired.version}")
    private String rideExpiredEventVersion;

    @Value("${app.dispatch.search-timeout-seconds}")
    private long searchTimeoutSeconds;

    @Transactional
    public void handleRideRequested(RideRequestedEvent event) {
        log.info(
            "Dispatch received ride request: tripId={} riderId={} pickup={} destination={} type={} version={}",
            event.tripId(),
            event.riderId(),
            event.pickupLocation(),
            event.destination(),
            event.eventType(),
            event.eventVersion());

        // Already handled, or cancelled before the request got here
        if (rideDispatchRepository.existsByTripId(event.tripId())) {
            log.info("Ignoring ride request for known tripId={}", event.tripId());
            return;
        }

        RideDispatch rideDispatch = new RideDispatch();
        rideDispatch.setTripId(event.tripId());
        rideDispatch.setRiderId(event.riderId());
        rideDispatch.setPickupLocation(event.pickupLocation());
        rideDispatch.setDestination(event.destination());
        rideDispatch.setSearchStartedAt(LocalDateTime.now());
        assignNearestDriver(rideDispatch);
    }

    /** Offers a declined ride to the next nearest driver who has not already turned it down. */
    @Transactional
    public void handleRideDeclined(RideDeclinedEvent event) {
        RideDispatch rideDispatch = rideDispatchRepository.findForUpdate(event.tripId())
            .orElseThrow(() -> new IllegalStateException("No dispatch found for tripId=" + event.tripId()));
        if (rideDispatch.getStatus() != DispatchStatus.MATCHED || !event.driverId().equals(rideDispatch.getDriverId())) {
            log.info("Ignoring stale decline: tripId={} driverId={}", event.tripId(), event.driverId());
            return;
        }
        log.info("Re-dispatching tripId={} after {} from driverId={}", event.tripId(), event.status(), event.driverId());
        // A busy driver did not turn the ride down, so they can still be offered it later
        if (!DRIVER_BUSY.equals(event.status())) {
            rideDispatch.getDeclinedDriverIds().add(event.driverId());
        }
        rideDispatch.setDriverId(null);
        rideDispatch.setSearchStartedAt(LocalDateTime.now());
        assignNearestDriver(rideDispatch);
    }

    @Transactional
    public void handleRideCancelled(RideCancelledEvent event) {
        // The cancellation can overtake the request, as they are on different topics. Recording
        // it anyway means the request is ignored when it arrives.
        RideDispatch rideDispatch = rideDispatchRepository.findForUpdate(event.tripId())
            .orElseGet(() -> RideDispatch.builder().tripId(event.tripId()).riderId(event.riderId()).build());
        rideDispatch.setStatus(DispatchStatus.CANCELLED);
        rideDispatchRepository.saveAndFlush(rideDispatch);
        log.info("Dispatch cancelled for tripId={}", event.tripId());
    }

    /** Tries again for a ride that is still waiting for a driver. */
    @Transactional
    public void retrySearch(Long tripId) {
        Optional<RideDispatch> waiting = rideDispatchRepository.findForUpdate(tripId)
            .filter(rideDispatch -> rideDispatch.getStatus() == DispatchStatus.SEARCHING);
        waiting.ifPresent(this::assignNearestDriver);
    }

    private void assignNearestDriver(RideDispatch rideDispatch) {
        String driverId = findMatchingDriver(rideDispatch.getPickupLocation(), rideDispatch.getDeclinedDriverIds());
        if (driverId != null) {
            rideDispatch.setDriverId(driverId);
            rideDispatch.setStatus(DispatchStatus.MATCHED);
            publishDriverAssigned(rideDispatchRepository.save(rideDispatch));
            return;
        }

        LocalDateTime deadline = rideDispatch.getSearchStartedAt().plusSeconds(searchTimeoutSeconds);
        if (LocalDateTime.now().isBefore(deadline)) {
            rideDispatch.setStatus(DispatchStatus.SEARCHING); // the retry job picks it up
            rideDispatchRepository.save(rideDispatch);
            log.debug("No driver available yet for tripId={}", rideDispatch.getTripId());
        } else {
            rideDispatch.setStatus(DispatchStatus.EXPIRED);
            rideDispatchRepository.save(rideDispatch);
            publish(rideExpiredTopic, rideExpiredEventType, rideExpiredEventVersion, rideDispatch,
                new RideExpiredEvent(rideDispatch.getTripId(), rideDispatch.getRiderId(), LocalDateTime.now()));
            log.info("Gave up finding a driver for tripId={}", rideDispatch.getTripId());
        }
    }

    private String findMatchingDriver(String pickupLocation, Set<String> excludedDriverIds) {
        double longitude;
        double latitude;
        try {
            String[] parts = pickupLocation.split(",");
            if (parts.length != 2) {
                throw new IllegalArgumentException("expected \"longitude,latitude\"");
            }
            longitude = Double.parseDouble(parts[0].trim());
            latitude = Double.parseDouble(parts[1].trim());
        } catch (RuntimeException e) {
            log.warn("Invalid pickupLocation={}, cannot match drivers", pickupLocation);
            return null;
        }
        return driverLocationQueryRepository
            .findNearestDriverId(longitude, latitude, excludedDriverIds)
            .orElse(null);
    }

    private void publishDriverAssigned(RideDispatch rideDispatch) {
        LocalDateTime now = LocalDateTime.now();
        publish(rideDispatchTopic, rideDispatchEventType, rideDispatchEventVersion, rideDispatch,
            new RideDispatchEvent(
                rideDispatch.getTripId(),
                rideDispatch.getRiderId(),
                rideDispatch.getDriverId(),
                rideDispatch.getPickupLocation(), // So that driver-service doesn't have to call back immediately.
                rideDispatch.getDestination(),
                now,
                now));
        log.info("Ride dispatch event published for tripId={} riderId={} driverId={}",
            rideDispatch.getTripId(), rideDispatch.getRiderId(), rideDispatch.getDriverId());
    }

    // TODO: Add a retry mechanism for the Kafka send
    private void publish(String topic, String eventType, String eventVersion, RideDispatch rideDispatch, Object event) {
        String payload;
        try {
            payload = objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize " + event.getClass().getSimpleName(), e);
        }
        Message<String> message = MessageBuilder.withPayload(payload)
            .setHeader(KafkaHeaders.TOPIC, topic)
            .setHeader(KafkaHeaders.KEY, rideDispatch.getId().toString())
            .setHeader("eventType", eventType)
            .setHeader("eventVersion", eventVersion)
            .build();
        kafkaTemplate.send(message);
    }
}
