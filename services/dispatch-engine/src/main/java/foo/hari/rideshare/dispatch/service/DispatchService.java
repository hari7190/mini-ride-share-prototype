package foo.hari.rideshare.dispatch.service;

import foo.hari.rideshare.dispatch.dto.RideDeclinedEvent;
import foo.hari.rideshare.dispatch.dto.RideRequestedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import foo.hari.rideshare.dispatch.entity.RideDispatch;
import foo.hari.rideshare.dispatch.entity.DispatchStatus;
import foo.hari.rideshare.dispatch.repository.RideDispatchRepository;
import foo.hari.rideshare.dispatch.repository.DriverLocationQueryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import foo.hari.rideshare.dispatch.dto.RideDispatchEvent;
import java.time.LocalDateTime;
import java.util.Set;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.beans.factory.annotation.Value;

@Service
@Slf4j
public class DispatchService {
    @Autowired
    private RideDispatchRepository rideDispatchRepository;

    @Autowired
    private DriverLocationQueryRepository driverLocationQueryRepository;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${app.kafka.topics.ride-dispatch}")
    private String rideRequestsTopic;

    @Value("${app.kafka.events.ride-dispatch.type}")
    private String rideDispatchEventType;

    @Value("${app.kafka.events.ride-dispatch.version}")
    private String rideDispatchEventVersion;

    public void handleRideRequested(RideRequestedEvent event) {
        log.info(
            "Dispatch received ride request: tripId={} riderId={} pickup={} destination={} type={} version={}",
            event.tripId(),
            event.riderId(),
            event.pickupLocation(),
            event.destination(),
            event.eventType(),
            event.eventVersion());

        RideDispatch rideDispatch = new RideDispatch();
        rideDispatch.setTripId(event.tripId());
        rideDispatch.setRiderId(event.riderId());
        rideDispatch.setPickupLocation(event.pickupLocation());
        rideDispatch.setDestination(event.destination());
        assignNearestDriver(rideDispatch);
    }

    /** Offers a declined ride to the next nearest driver who has not already turned it down. */
    public void handleRideDeclined(RideDeclinedEvent event) {
        RideDispatch rideDispatch = rideDispatchRepository.findByTripId(event.tripId())
            .orElseThrow(() -> new IllegalStateException("No dispatch found for tripId=" + event.tripId()));
        if (rideDispatch.getStatus() != DispatchStatus.MATCHED || !event.driverId().equals(rideDispatch.getDriverId())) {
            log.info("Ignoring stale decline: tripId={} driverId={}", event.tripId(), event.driverId());
            return;
        }
        log.info("Re-dispatching tripId={} after decline by driverId={}", event.tripId(), event.driverId());
        rideDispatch.getDeclinedDriverIds().add(event.driverId());
        rideDispatch.setDriverId(null);
        assignNearestDriver(rideDispatch);
    }

    private void assignNearestDriver(RideDispatch rideDispatch) {
        rideDispatch.setStatus(DispatchStatus.SEARCHING);
        rideDispatch = rideDispatchRepository.save(rideDispatch);

        String driverId = findMatchingDriver(rideDispatch.getPickupLocation(), rideDispatch.getDestination(), rideDispatch.getDeclinedDriverIds());
        if (driverId == null) {
            rideDispatch.setStatus(DispatchStatus.FAILED);
            rideDispatchRepository.save(rideDispatch);
            log.info("No matching driver found for tripId={} riderId={}", rideDispatch.getTripId(), rideDispatch.getRiderId());
            return;
        }

        rideDispatch.setDriverId(driverId);
        rideDispatch.setStatus(DispatchStatus.MATCHED);
        RideDispatch saved = rideDispatchRepository.save(rideDispatch);
        publishDriverAssignedEvent(saved.getTripId(), saved.getRiderId(), driverId, saved.getPickupLocation(), saved.getDestination(), saved);
        log.info("Ride dispatch event published for tripId={} riderId={} driverId={}", saved.getTripId(), saved.getRiderId(), driverId);
    }

    private String findMatchingDriver(String pickupLocation, String destination, Set<String> excludedDriverIds) {
        log.debug("Finding nearest driver to pickup={} destination={}", pickupLocation, destination);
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
            log.warn("Invalid pickupLocation={}, cannot match drivers", pickupLocation, e);
            return null;
        }

        return driverLocationQueryRepository
            .findNearestDriverId(longitude, latitude, excludedDriverIds)
            .orElse(null);
    }

    // TODO: Add a retry mechanism for the Kafka send
    private void publishDriverAssignedEvent(Long tripId, String riderId, String driverId, String pickupLocation, String destination, RideDispatch saved) {

        RideDispatchEvent rideDispatchEvent = new RideDispatchEvent(
            tripId,
            riderId,
            driverId,
            pickupLocation, //So that driver-service dont' have to call back immediately.
            destination,
            LocalDateTime.now(),
            LocalDateTime.now()
        );

        String payload;
        try {
            payload = objectMapper.writeValueAsString(rideDispatchEvent);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize ride dispatch event", e);
        }

        try {
        Message<String> eventMessage = MessageBuilder.withPayload(payload)
        .setHeader(KafkaHeaders.TOPIC, rideRequestsTopic)
        .setHeader(KafkaHeaders.KEY, saved.getId().toString())
        .setHeader("eventType", rideDispatchEventType)
        .setHeader("eventVersion", rideDispatchEventVersion)
        .build();

        kafkaTemplate.send(eventMessage);
        } catch (KafkaException e) {
            log.error("Error sending ride dispatch event for tripId={} riderId={} driverId={}", tripId, riderId, driverId, e);
            throw new IllegalStateException("Could not send ride dispatch event", e);
        }
    }

}
