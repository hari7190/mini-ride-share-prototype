package foo.hari.rideshare.rider.service;

import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.LocalDateTime;
import foo.hari.rideshare.rider.entity.CancelReason;
import foo.hari.rideshare.rider.dto.RideCancelledEvent;
import java.util.Optional;
import org.springframework.transaction.annotation.Transactional;
import foo.hari.rideshare.rider.dto.RideStatusDTO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.rider.dto.RideRequestedEvent;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import foo.hari.rideshare.rider.entity.Ride;
import foo.hari.rideshare.rider.dto.RideRequestDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import lombok.extern.slf4j.Slf4j;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.PrecisionModel;
import foo.hari.rideshare.rider.repository.RideRepository;
import foo.hari.rideshare.rider.entity.RideStatus;

@Service
@Slf4j
public class RiderService {
    private static final GeometryFactory GEOMETRY_FACTORY =
            new GeometryFactory(new PrecisionModel(), 4326);

    @Autowired
    private RideRepository rideRepository;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${app.kafka.topics.ride-requests}")
    private String rideRequestsTopic;

    @Value("${app.kafka.events.ride-requested.type}")
    private String rideRequestedEventType;

    @Value("${app.kafka.events.ride-requested.version}")
    private String rideRequestedEventVersion;

    @Value("${app.kafka.topics.ride-cancelled}")
    private String rideCancelledTopic;

    @Value("${app.kafka.events.ride-cancelled.type}")
    private String rideCancelledEventType;

    @Value("${app.kafka.events.ride-cancelled.version}")
    private String rideCancelledEventVersion;

    //create createRideRequest method
    public Ride createRideRequest(RideRequestDTO rideRequestDTO, String riderIdSubject) {
        UUID riderId = UUID.fromString(riderIdSubject);

        log.info("Creating ride request for riderId={} pickupLocation={} destination={}"
        , riderId, rideRequestDTO.pickupLocation(), rideRequestDTO.destination());

        // 1. Convert DTO to Model (Mapping)
        Ride trip = new Ride();
        trip.setRiderId(riderId);
        trip.setPickupLocation(convertToPoint(rideRequestDTO.pickupLocation()));
        trip.setDestination(convertToPoint(rideRequestDTO.destination()));
        trip.setStatus(RideStatus.PENDING);

        // 2. Save the trip to the database
        Ride saved = rideRepository.save(trip);

        // 3. Publish a structured, versioned event for downstream matching services
        RideRequestedEvent rideRequestedEvent = new RideRequestedEvent(
                UUID.randomUUID().toString(),
                rideRequestedEventType,
                rideRequestedEventVersion,
                Instant.now().toString(),
                saved.getId(),
                saved.getRiderId().toString(),
                saved.getPickupLocation().getCoordinate().x + ", " + saved.getPickupLocation().getCoordinate().y,
                saved.getDestination().getCoordinate().x + ", " + saved.getDestination().getCoordinate().y,
                saved.getStatus().toString()
        );

        String payload;
        try {
            payload = objectMapper.writeValueAsString(rideRequestedEvent);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize ride request event", e);
        }

        Message<String> eventMessage = MessageBuilder.withPayload(payload)
                .setHeader(KafkaHeaders.TOPIC, rideRequestsTopic)
                .setHeader(KafkaHeaders.KEY, saved.getId().toString())
                .setHeader("eventType", rideRequestedEventType)
                .setHeader("eventVersion", rideRequestedEventVersion)
                .build();

        kafkaTemplate.send(eventMessage);

        return saved;
    }

    /** Empty when the ride does not exist or belongs to another rider. */
    public Optional<RideStatusDTO> getRideStatus(Long rideId, String riderId) {
        return rideRepository.findByIdAndRiderId(rideId, UUID.fromString(riderId))
                .map(ride -> new RideStatusDTO(ride.getId(), ride.getStatus(), ride.getDriverId(), ride.getCancelReason()));
    }

    /** Cancels one of the rider's own rides at any point before it is completed. */
    @Transactional
    public void cancelRide(Long rideId, String riderId) {
        Ride ride = rideRepository.findForUpdate(rideId)
                .filter(r -> UUID.fromString(riderId).equals(r.getRiderId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ride not found"));
        if (ride.getStatus() == RideStatus.COMPLETED || ride.getStatus() == RideStatus.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ride is already " + ride.getStatus());
        }
        ride.setCancelReason(CancelReason.RIDER_CANCELLED);
        update(ride, RideStatus.CANCELLED, ride.getDriverId());
        publishCancelled(ride);
    }

    // Ride events come from different Kafka topics, so they can arrive out of order.
    // Each update below only applies if it still makes sense for the ride's current state.

    @Transactional
    public void markMatched(Long rideId, String driverId) {
        Ride ride = lockRide(rideId);
        if (ride.getStatus() != RideStatus.PENDING && ride.getStatus() != RideStatus.MATCHED) {
            log.info("Ignoring match for rideId={} in status={}", rideId, ride.getStatus());
            releaseDriverIfCancelled(ride);
            return;
        }
        update(ride, RideStatus.MATCHED, UUID.fromString(driverId));
    }

    @Transactional
    public void markDeclined(Long rideId, String driverId) {
        Ride ride = lockRide(rideId);
        // If the next driver's match was handled first, the ride is no longer this driver's to give back
        if (ride.getStatus() != RideStatus.MATCHED || !UUID.fromString(driverId).equals(ride.getDriverId())) {
            log.info("Ignoring stale decline for rideId={} by driverId={}", rideId, driverId);
            return;
        }
        update(ride, RideStatus.PENDING, null);
    }

    @Transactional
    public void markAccepted(Long rideId, String driverId) {
        Ride ride = lockRide(rideId);
        if (ride.getStatus() == RideStatus.COMPLETED || ride.getStatus() == RideStatus.CANCELLED) {
            log.info("Ignoring accept for rideId={} in status={}", rideId, ride.getStatus());
            releaseDriverIfCancelled(ride);
            return;
        }
        update(ride, RideStatus.ACCEPTED, UUID.fromString(driverId));
    }

    @Transactional
    public void markCompleted(Long rideId, String driverId) {
        Ride ride = lockRide(rideId);
        ride.setCancelReason(null); // the driver finished before hearing about a late cancellation
        update(ride, RideStatus.COMPLETED, UUID.fromString(driverId));
    }

    /** Dispatch gave up looking for a driver. */
    @Transactional
    public void markExpired(Long rideId) {
        Ride ride = lockRide(rideId);
        // MATCHED is possible when the last driver's decline has not been handled here yet
        if (ride.getStatus() != RideStatus.PENDING && ride.getStatus() != RideStatus.MATCHED) {
            log.info("Ignoring expiry for rideId={} in status={}", rideId, ride.getStatus());
            return;
        }
        ride.setCancelReason(CancelReason.NO_DRIVER_AVAILABLE);
        update(ride, RideStatus.CANCELLED, null);
    }

    /** A driver was given this ride around the time it was cancelled; repeat the news so they are freed. */
    private void releaseDriverIfCancelled(Ride ride) {
        if (ride.getStatus() == RideStatus.CANCELLED) {
            publishCancelled(ride);
        }
    }

    private void publishCancelled(Ride ride) {
        String payload;
        try {
            payload = objectMapper.writeValueAsString(
                    new RideCancelledEvent(ride.getId(), ride.getRiderId().toString(), LocalDateTime.now()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize ride cancelled event", e);
        }
        kafkaTemplate.send(MessageBuilder.withPayload(payload)
                .setHeader(KafkaHeaders.TOPIC, rideCancelledTopic)
                .setHeader(KafkaHeaders.KEY, ride.getId().toString())
                .setHeader("eventType", rideCancelledEventType)
                .setHeader("eventVersion", rideCancelledEventVersion)
                .build());
    }

    private Ride lockRide(Long rideId) {
        return rideRepository.findForUpdate(rideId)
                .orElseThrow(() -> new IllegalStateException("Ride not found: " + rideId));
    }

    private void update(Ride ride, RideStatus status, UUID driverId) {
        ride.setStatus(status);
        ride.setDriverId(driverId);
        rideRepository.save(ride);
        log.info("rideId={} is now {} driverId={}", ride.getId(), status, driverId);
    }

    private Point convertToPoint(String location) {
        String[] parts = location.split(",");
        if (parts.length != 2) {
            throw new IllegalArgumentException("currentLocation must be \"longitude,latitude\"");
        }
        double longitude = Double.parseDouble(parts[0].trim());
        double latitude = Double.parseDouble(parts[1].trim());
        return GEOMETRY_FACTORY.createPoint(new Coordinate(longitude, latitude));
    }
}
