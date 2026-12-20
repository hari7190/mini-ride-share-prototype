package foo.hari.rideshare.charging.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.charging.service.ChargeService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class PaymentPendingListenerTest {

    private final ChargeService chargeService = mock(ChargeService.class);
    private final PaymentPendingListener listener = new PaymentPendingListener(chargeService, new ObjectMapper());

    @Test
    void pendingPayment_isHandedOn() {
        receive("{\"paymentId\":\"p1\",\"rideId\":42,\"total\":11.87}");
        verify(chargeService).handlePaymentPending("p1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "{}"})
    void unreadableEvents_areSkipped(String payload) {
        receive(payload);
        verifyNoInteractions(chargeService);
    }

    private void receive(String payload) {
        listener.onPaymentPending(new ConsumerRecord<>("payment-pending.v1", 0, 5L, "42", payload));
    }
}
