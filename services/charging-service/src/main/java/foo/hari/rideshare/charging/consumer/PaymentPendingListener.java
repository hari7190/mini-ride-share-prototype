package foo.hari.rideshare.charging.consumer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.charging.dto.PaymentPendingEvent;
import foo.hari.rideshare.charging.service.ChargeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class PaymentPendingListener {

    private final ChargeService chargeService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "${app.kafka.topics.payment-pending}")
    public void onPaymentPending(ConsumerRecord<String, String> message) {
        PaymentPendingEvent event;
        try {
            event = objectMapper.readValue(message.value(), PaymentPendingEvent.class);
        } catch (JsonProcessingException e) {
            log.error("Skipping unreadable payment pending event at partition={} offset={}: {}",
                message.partition(), message.offset(), e.getMessage());
            return;
        }
        if (event.paymentId() == null) {
            log.error("Skipping payment pending event without paymentId at partition={} offset={}",
                message.partition(), message.offset());
            return;
        }
        chargeService.handlePaymentPending(event.paymentId());
    }
}
