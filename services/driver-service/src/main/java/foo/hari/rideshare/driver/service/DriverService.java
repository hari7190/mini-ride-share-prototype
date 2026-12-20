package foo.hari.rideshare.driver.service;

import foo.hari.rideshare.driver.dto.RideCancelledEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.driver.dto.RideAcceptedEvent;
import foo.hari.rideshare.driver.dto.RideCompletedEvent;
import foo.hari.rideshare.driver.dto.RideDTO;
import foo.hari.rideshare.driver.dto.RideDeclinedEvent;
import foo.hari.rideshare.driver.dto.RideDispatchEvent;
import foo.hari.rideshare.driver.dto.UserCreatedEvent;
import foo.hari.rideshare.driver.entity.Driver;
import foo.hari.rideshare.driver.entity.DriverStatus;
import foo.hari.rideshare.driver.entity.RideStatus;
import foo.hari.rideshare.driver.repository.DriverRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
@Slf4j
public class DriverService {

    @Autowired
    private DriverRepository driverRepository;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${app.kafka.topics.ride-accepted}")
    private String rideAcceptedTopic;

    @Value("${app.kafka.events.ride-accepted.type}")
    private String rideAcceptedEventType;

    @Value("${app.kafka.events.ride-accepted.version}")
    private String rideAcceptedEventVersion;

    @Value("${app.kafka.topics.driver-declined}")
    private String driverDeclinedTopic;

    @Value("${app.kafka.events.driver-declined.type}")
    private String driverDeclinedEventType;

    @Value("${app.kafka.events.driver-declined.version}")
    private String driverDeclinedEventVersion;

    @Value("${app.kafka.topics.ride-completed}")
    private String rideCompletedTopic;

    @Value("${app.kafka.events.ride-completed.type}")
    private String rideCompletedEventType;

    @Value("${app.kafka.events.ride-completed.version}")
    private String rideCompletedEventVersion;

    /** The driver's current ride, or empty when none is assigned. */
    public Optional<RideDTO> fetchRide(String driverId) {
        Driver driver = driverRepository.findById(parseDriverId(driverId))
                .orElseThrow(DriverService::driverNotFound);
        return Optional.ofNullable(driver.getCurrentTripId())
                .map(tripId -> new RideDTO(tripId, driver.getCurrentTripStatus()));
    }

    @Transactional
    public String acceptRide(String driverId) {
        Driver driver = lockDriver(driverId);
        requireTripStatus(driver, RideStatus.MATCHED, "No ride is waiting to be accepted");

        driver.setCurrentTripStatus(RideStatus.ACCEPTED);
        driverRepository.save(driver);

        Long tripId = driver.getCurrentTripId().longValue();
        publish(rideAcceptedTopic, rideAcceptedEventType, rideAcceptedEventVersion, tripId,
                new RideAcceptedEvent(tripId, driverId, LocalDateTime.now()));
        return "ride-confirmed";
    }

    @Transactional
    public String declineRide(String driverId, RideDTO rideDTO) {
        if (rideDTO == null || rideDTO.rideId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "rideId is required");
        }
        Driver driver = lockDriver(driverId);
        requireTripStatus(driver, RideStatus.MATCHED, "No ride is waiting to be declined");
        if (!rideDTO.rideId().equals(driver.getCurrentTripId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This ride is not assigned to the driver");
        }

        releaseDriver(driver);
        publishDeclined(rideDTO.rideId(), driverId, RideStatus.DECLINED);
        return "decline-confirmed";
    }

    @Transactional
    public String rideFinish(String driverId) {
        Driver driver = lockDriver(driverId);
        requireTripStatus(driver, RideStatus.ACCEPTED, "No accepted ride to finish");

        Long tripId = driver.getCurrentTripId().longValue();
        releaseDriver(driver);
        publish(rideCompletedTopic, rideCompletedEventType, rideCompletedEventVersion, tripId,
                new RideCompletedEvent(tripId, driverId, LocalDateTime.now()));
        return "ride-finished";
    }

    @Transactional
    public String goOnline(String driverId) {
        Driver driver = lockDriver(driverId);
        if (driver.getStatus() != DriverStatus.BUSY) {
            driver.setStatus(DriverStatus.ONLINE);
            driverRepository.save(driver);
        }
        return "online";
    }

    /** Stops the driver being offered rides. They must finish or decline a current ride first. */
    @Transactional
    public String goOffline(String driverId) {
        Driver driver = lockDriver(driverId);
        if (driver.getStatus() == DriverStatus.BUSY) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Finish or decline the current ride first");
        }
        driver.setStatus(DriverStatus.OFFLINE);
        driverRepository.save(driver);
        return "offline";
    }

    @Transactional
    public void handleDriverAssigned(RideDispatchEvent event) {
        log.info("Handling driver assigned event: tripId={} riderId={} driverId={}", event.tripId(), event.riderId(), event.driverId());

        Driver driver = lockDriver(event.driverId());
        BigInteger tripId = BigInteger.valueOf(event.tripId());

        if (driver.getStatus() == DriverStatus.BUSY) {
            if (tripId.equals(driver.getCurrentTripId())) {
                log.info("Ignoring repeated assignment of tripId={} to driverId={}", tripId, event.driverId());
                return;
            }
            // Two rides can pick the same driver before the first marks them BUSY. Keep the
            // first ride and hand this one back so dispatch finds someone else.
            log.info("driverId={} is busy with tripId={}, handing back tripId={}", event.driverId(), driver.getCurrentTripId(), tripId);
            publishDeclined(tripId, event.driverId(), RideStatus.DRIVER_BUSY);
            return;
        }

        if (driver.getStatus() == DriverStatus.OFFLINE) {
            log.info("driverId={} went offline, handing back tripId={}", event.driverId(), tripId);
            publishDeclined(tripId, event.driverId(), RideStatus.DRIVER_BUSY);
            return;
        }
        // The cancellation is on another topic, so it may have been handled already
        if (driverRepository.findRideStatusForShare(event.tripId()).filter("CANCELLED"::equals).isPresent()) {
            log.info("Ignoring assignment of cancelled tripId={} to driverId={}", tripId, event.driverId());
            return;
        }
        driver.setStatus(DriverStatus.BUSY);
        driver.setCurrentTripId(tripId);
        driver.setCurrentTripStatus(RideStatus.MATCHED);
        driverRepository.save(driver);
    }

    /** Frees the driver holding the ride, if any. */
    @Transactional
    public void handleRideCancelled(RideCancelledEvent event) {
        driverRepository.findByTripForUpdate(BigInteger.valueOf(event.tripId())).ifPresent(driver -> {
            log.info("tripId={} was cancelled, releasing driverId={}", event.tripId(), driver.getDriverId());
            releaseDriver(driver);
        });
    }

    public void handleUserCreated(UserCreatedEvent event) {
        log.info("Handling user created event: userId={} username={} role={}", event.userId(), event.username(), event.role());

        // user-created is published for every role; only drivers belong in this service
        if (!"DRIVER".equals(event.role())) {
            log.info("Ignoring user created event for non-driver userId={} role={}", event.userId(), event.role());
            return;
        }

        UUID userId = parseDriverId(event.userId());
        driverRepository.findById(userId)
                .orElseGet(() -> driverRepository.save(
                        Driver.builder()
                                .driverId(userId)
                                .name(event.username()) // from UserCreatedEvent
                                .status(DriverStatus.ONLINE) // or OFFLINE, your default choice
                                .currentVehicle(null)
                                .build()
                ));

        log.info("Driver registered for driverId={}", userId);
    }

    private Driver lockDriver(String driverId) {
        return driverRepository.findForUpdate(parseDriverId(driverId))
                .orElseThrow(DriverService::driverNotFound);
    }

    private void releaseDriver(Driver driver) {
        driver.setStatus(DriverStatus.ONLINE);
        driver.setCurrentTripId(null);
        driver.setCurrentTripStatus(null);
        driverRepository.save(driver);
    }

    private static void requireTripStatus(Driver driver, RideStatus expected, String message) {
        if (driver.getCurrentTripId() == null || driver.getCurrentTripStatus() != expected) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, message);
        }
    }

    private static ResponseStatusException driverNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Driver not found");
    }

    private static UUID parseDriverId(String driverId) {
        return UUID.fromString(driverId);
    }

    private void publishDeclined(BigInteger tripId, String driverId, RideStatus reason) {
        LocalDateTime now = LocalDateTime.now();
        publish(driverDeclinedTopic, driverDeclinedEventType, driverDeclinedEventVersion, tripId.longValue(),
                new RideDeclinedEvent(tripId, driverId, reason, now, now));
    }

    private void publish(String topic, String eventType, String eventVersion, Long tripId, Object event) {
        String payload;
        try {
            payload = objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize " + event.getClass().getSimpleName(), e);
        }
        Message<String> message = MessageBuilder.withPayload(payload)
                .setHeader(KafkaHeaders.TOPIC, topic)
                .setHeader(KafkaHeaders.KEY, tripId.toString())
                .setHeader("eventType", eventType)
                .setHeader("eventVersion", eventVersion)
                .build();
        kafkaTemplate.send(message);
        log.info("{} sent for tripId={}", event.getClass().getSimpleName(), tripId);
    }
}
