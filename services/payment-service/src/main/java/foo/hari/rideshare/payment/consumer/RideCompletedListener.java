package foo.hari.rideshare.payment.consumer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.payment.dto.RideCompletedEvent;
import foo.hari.rideshare.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class RideCompletedListener {

    private final PaymentService paymentService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "${app.kafka.topics.ride-completed}")
    public void onRideCompleted(ConsumerRecord<String, String> message) {
        Long rideId;
        UUID driverId;
        try {
            RideCompletedEvent event = objectMapper.readValue(message.value(), RideCompletedEvent.class);
            if (event.tripId() == null || event.driverId() == null) {
                throw new IllegalArgumentException("tripId or driverId is missing");
            }
            rideId = event.tripId();
            driverId = UUID.fromString(event.driverId());
        } catch (JsonProcessingException | IllegalArgumentException e) {
            log.error("Skipping unreadable ride completed event at partition={} offset={}: {}",
                message.partition(), message.offset(), e.getMessage());
            return;
        }
        paymentService.handleRideCompleted(rideId, driverId, Instant.ofEpochMilli(message.timestamp()));
    }
}
