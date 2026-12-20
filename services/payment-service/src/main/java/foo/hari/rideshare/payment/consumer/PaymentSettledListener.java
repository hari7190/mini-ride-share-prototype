package foo.hari.rideshare.payment.consumer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.payment.dto.PaymentSettledEvent;
import foo.hari.rideshare.payment.entity.PaymentStatus;
import foo.hari.rideshare.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Results from charging-service. Reads from the start of the topics, so that no result is missed. */
@Component
@RequiredArgsConstructor
@Slf4j
public class PaymentSettledListener {

    private final PaymentService paymentService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "${app.kafka.topics.payment-completed}", properties = "auto.offset.reset=earliest")
    public void onPaymentCompleted(ConsumerRecord<String, String> message) {
        settle(message, PaymentStatus.PAID);
    }

    @KafkaListener(topics = "${app.kafka.topics.payment-failed}", properties = "auto.offset.reset=earliest")
    public void onPaymentFailed(ConsumerRecord<String, String> message) {
        settle(message, PaymentStatus.FAILED);
    }

    private void settle(ConsumerRecord<String, String> message, PaymentStatus status) {
        PaymentSettledEvent event;
        try {
            event = objectMapper.readValue(message.value(), PaymentSettledEvent.class);
            if (event.paymentId() == null) {
                throw new IllegalArgumentException("paymentId is missing");
            }
        } catch (JsonProcessingException | IllegalArgumentException e) {
            log.error("Skipping unreadable event from topic={} partition={} offset={}: {}",
                message.topic(), message.partition(), message.offset(), e.getMessage());
            return;
        }
        paymentService.settle(event, status);
    }
}
