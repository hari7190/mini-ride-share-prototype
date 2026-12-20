package foo.hari.rideshare.charging.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.charging.dto.PaymentCompletedEvent;
import foo.hari.rideshare.charging.dto.PaymentFailedEvent;
import foo.hari.rideshare.charging.entity.Charge;
import foo.hari.rideshare.charging.entity.ChargeStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Tells payment-service how a charge ended. The same result can be sent more than once. */
@Component
@RequiredArgsConstructor
public class ChargeResultPublisher {

    private static final long SEND_TIMEOUT_SECONDS = 30;

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.topics.payment-completed}")
    private String completedTopic;

    @Value("${app.kafka.events.payment-completed.type}")
    private String completedType;

    @Value("${app.kafka.events.payment-completed.version}")
    private String completedVersion;

    @Value("${app.kafka.topics.payment-failed}")
    private String failedTopic;

    @Value("${app.kafka.events.payment-failed.type}")
    private String failedType;

    @Value("${app.kafka.events.payment-failed.version}")
    private String failedVersion;

    /** @throws KafkaException if Kafka did not confirm the event */
    public void publish(Charge charge) {
        if (charge.getStatus() == ChargeStatus.SUCCEEDED) {
            send(completedTopic, completedType, completedVersion, charge, new PaymentCompletedEvent(
                charge.getPaymentId(), charge.getRideId(), charge.getAmount(), charge.getCurrency(),
                charge.getGatewayReference(), charge.getSettledAt()));
        } else {
            send(failedTopic, failedType, failedVersion, charge, new PaymentFailedEvent(
                charge.getPaymentId(), charge.getRideId(), charge.getDeclineReason(),
                charge.getGatewayReference(), charge.getSettledAt()));
        }
    }

    private void send(String topic, String type, String version, Charge charge, Object event) {
        String payload;
        try {
            payload = objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize " + event, e);
        }
        Message<String> message = MessageBuilder.withPayload(payload)
            .setHeader(KafkaHeaders.TOPIC, topic)
            .setHeader(KafkaHeaders.KEY, charge.getRideId().toString())
            .setHeader("eventType", type)
            .setHeader("eventVersion", version)
            .build();
        try {
            kafkaTemplate.send(message).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException e) {
            throw new KafkaException("Could not publish the result for paymentId=" + charge.getPaymentId(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KafkaException("Interrupted while publishing the result for paymentId=" + charge.getPaymentId(), e);
        }
    }
}
