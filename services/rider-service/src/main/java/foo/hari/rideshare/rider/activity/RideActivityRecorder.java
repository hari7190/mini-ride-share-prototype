package foo.hari.rideshare.rider.activity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Keeps a history of everything that happens to rides, built only from the Kafka events. */
@Component
@Slf4j
public class RideActivityRecorder {

    private final RideActivityRepository repository;
    private final ObjectMapper objectMapper;
    private final Map<String, ActivityType> typesByTopic;

    public RideActivityRecorder(
            RideActivityRepository repository,
            ObjectMapper objectMapper,
            @Value("${app.kafka.topics.user-created}") String userCreated,
            @Value("${app.kafka.topics.ride-requests}") String rideRequests,
            @Value("${app.kafka.topics.driver-assigned}") String driverAssigned,
            @Value("${app.kafka.topics.ride-declined}") String rideDeclined,
            @Value("${app.kafka.topics.ride-accepted}") String rideAccepted,
            @Value("${app.kafka.topics.ride-completed}") String rideCompleted,
            @Value("${app.kafka.topics.ride-cancelled}") String rideCancelled,
            @Value("${app.kafka.topics.ride-expired}") String rideExpired) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.typesByTopic = Map.of(
                userCreated, ActivityType.USER_REGISTERED,
                rideRequests, ActivityType.RIDE_REQUESTED,
                driverAssigned, ActivityType.DRIVER_MATCHED,
                rideDeclined, ActivityType.DRIVER_DECLINED,
                rideAccepted, ActivityType.RIDE_ACCEPTED,
                rideCompleted, ActivityType.RIDE_COMPLETED,
                rideCancelled, ActivityType.RIDE_CANCELLED,
                rideExpired, ActivityType.RIDE_EXPIRED);
    }

    @KafkaListener(groupId = "${app.kafka.activity-group-id}", topics = {
            "${app.kafka.topics.user-created}",
            "${app.kafka.topics.ride-requests}",
            "${app.kafka.topics.driver-assigned}",
            "${app.kafka.topics.ride-declined}",
            "${app.kafka.topics.ride-accepted}",
            "${app.kafka.topics.ride-completed}",
            "${app.kafka.topics.ride-cancelled}",
            "${app.kafka.topics.ride-expired}"
    })
    public void onEvent(ConsumerRecord<String, String> message) {
        ActivityType type = typesByTopic.get(message.topic());
        Long tripId = null;
        UUID riderId;
        UUID driverId;
        try {
            JsonNode event = objectMapper.readTree(message.value());
            if (type == ActivityType.USER_REGISTERED) {
                String role = event.path("role").asText();
                UUID userId = uuid(event, "userId");
                riderId = "RIDER".equals(role) ? userId : null;
                driverId = "DRIVER".equals(role) ? userId : null;
                if (riderId == null && driverId == null) {
                    return;
                }
            } else {
                if (!event.path("tripId").canConvertToLong()) {
                    throw new IllegalArgumentException("no tripId");
                }
                tripId = event.path("tripId").longValue();
                riderId = uuid(event, "riderId");
                driverId = uuid(event, "driverId");
                if ("DRIVER_BUSY".equals(event.path("status").asText())) {
                    type = ActivityType.DRIVER_UNAVAILABLE;
                }
            }
        } catch (JsonProcessingException | IllegalArgumentException e) {
            log.warn("Not recording unreadable event from topic={} offset={}: {}",
                    message.topic(), message.offset(), e.getMessage());
            return;
        }
        // A cancellation is published again when a driver was matched too late to hear the first one
        if (type == ActivityType.RIDE_CANCELLED && repository.existsByTripIdAndType(tripId, type.name())) {
            return;
        }
        repository.record(message.topic(), message.partition(), message.offset(),
                Instant.ofEpochMilli(message.timestamp()), type.name(), tripId, riderId, driverId);
    }

    private static UUID uuid(JsonNode event, String field) {
        return event.hasNonNull(field) ? UUID.fromString(event.get(field).asText()) : null;
    }
}
