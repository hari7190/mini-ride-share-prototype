package foo.hari.rideshare.rider.service;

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
                .map(ride -> new RideStatusDTO(ride.getId(), ride.getStatus(), ride.getDriverId()));
    }

    // Ride events come from different Kafka topics, so they can arrive out of order.
    // Each update below only applies if it still makes sense for the ride's current state.

    @Transactional
    public void markMatched(Long rideId, String driverId) {
        Ride ride = lockRide(rideId);
        if (ride.getStatus() != RideStatus.PENDING && ride.getStatus() != RideStatus.MATCHED) {
            log.info("Ignoring match for rideId={} in status={}", rideId, ride.getStatus());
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
            return;
        }
        update(ride, RideStatus.ACCEPTED, UUID.fromString(driverId));
    }

    @Transactional
    public void markCompleted(Long rideId, String driverId) {
        update(lockRide(rideId), RideStatus.COMPLETED, UUID.fromString(driverId));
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
