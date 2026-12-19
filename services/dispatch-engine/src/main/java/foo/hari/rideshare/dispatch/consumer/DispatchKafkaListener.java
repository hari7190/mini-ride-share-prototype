package foo.hari.rideshare.dispatch.consumer;

import org.springframework.dao.DataIntegrityViolationException;
import foo.hari.rideshare.dispatch.dto.RideCancelledEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.dispatch.dto.RideDeclinedEvent;
import foo.hari.rideshare.dispatch.dto.RideRequestedEvent;
import foo.hari.rideshare.dispatch.service.DispatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class DispatchKafkaListener {

    private final ObjectMapper objectMapper;
    private final DispatchService dispatchService;

    @KafkaListener(topics = "${app.kafka.topics.ride-requests}")
    public void onRideRequested(
            String payload,
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key) {
        try {
            RideRequestedEvent event = objectMapper.readValue(payload, RideRequestedEvent.class);
            dispatchService.handleRideRequested(event);
        } catch (Exception e) {
            log.error("Failed to process ride request message key={} payload={}", key, payload, e);
        }
    }

    @KafkaListener(topics = "${app.kafka.topics.driver-declined}")
    public void onRideDeclined(String payload) {
        try {
            dispatchService.handleRideDeclined(objectMapper.readValue(payload, RideDeclinedEvent.class));
        } catch (Exception e) {
            log.error("Failed to process ride declined message payload={}", payload, e);
        }
    }

    @KafkaListener(topics = "${app.kafka.topics.ride-cancelled}")
    public void onRideCancelled(String payload) {
        try {
            RideCancelledEvent event = objectMapper.readValue(payload, RideCancelledEvent.class);
            try {
                dispatchService.handleRideCancelled(event);
            } catch (DataIntegrityViolationException e) {
                // The request was stored at the same moment; the row now exists, so this succeeds
                dispatchService.handleRideCancelled(event);
            }
        } catch (Exception e) {
            log.error("Failed to process ride cancelled message payload={}", payload, e);
        }
    }
}
