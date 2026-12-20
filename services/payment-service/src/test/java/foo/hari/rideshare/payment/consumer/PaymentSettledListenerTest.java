package foo.hari.rideshare.payment.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import foo.hari.rideshare.payment.dto.PaymentSettledEvent;
import foo.hari.rideshare.payment.entity.PaymentStatus;
import foo.hari.rideshare.payment.service.PaymentService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class PaymentSettledListenerTest {

    private static final Instant SETTLED_AT = Instant.parse("2026-12-19T22:00:05Z");

    private final PaymentService paymentService = mock(PaymentService.class);
    private final ObjectMapper objectMapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();
    private final PaymentSettledListener listener = new PaymentSettledListener(paymentService, objectMapper);

    @Test
    void completedPayment_isPaid() {
        listener.onPaymentCompleted(message("""
                {"paymentId":"p1","rideId":42,"amount":11.87,"currency":"CAD","gatewayReference":"ch_1","settledAt":"2026-12-19T22:00:05Z"}"""));
        verify(paymentService).settle(new PaymentSettledEvent("p1", "ch_1", null, SETTLED_AT), PaymentStatus.PAID);
    }

    @Test
    void failedPayment_keepsTheReason() {
        listener.onPaymentFailed(message("""
                {"paymentId":"p1","rideId":42,"reason":"card_declined","gatewayReference":"ch_1","settledAt":"2026-12-19T22:00:05Z"}"""));
        verify(paymentService).settle(new PaymentSettledEvent("p1", "ch_1", "card_declined", SETTLED_AT), PaymentStatus.FAILED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "{}"})
    void unreadableEvents_areSkipped(String payload) {
        listener.onPaymentCompleted(message(payload));
        verifyNoInteractions(paymentService);
    }

    private static ConsumerRecord<String, String> message(String payload) {
        return new ConsumerRecord<>("topic", 0, 5L, "42", payload);
    }
}
