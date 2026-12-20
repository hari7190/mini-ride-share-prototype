package foo.hari.rideshare.payment.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.payment.service.PaymentService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class RideCompletedListenerTest {

    private static final String DRIVER = "550e8400-e29b-41d4-a716-446655440009";

    private final PaymentService paymentService = mock(PaymentService.class);
    private final RideCompletedListener listener = new RideCompletedListener(paymentService, new ObjectMapper());

    @Test
    void completedRide_isHandledWithTheTimeOfTheEvent() {
        receive("{\"tripId\":42,\"driverId\":\"" + DRIVER + "\",\"completedAt\":\"2026-12-19T22:00:00\"}");
        verify(paymentService).handleRideCompleted(42L, UUID.fromString(DRIVER), Instant.ofEpochMilli(1000));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "{}", "{\"tripId\":42,\"driverId\":\"nobody\"}"})
    void unreadableEvents_areSkipped(String payload) {
        receive(payload);
        verifyNoInteractions(paymentService);
    }

    private void receive(String payload) {
        listener.onRideCompleted(new ConsumerRecord<>("ride-completed.v1", 0, 5L, 1000L, TimestampType.CREATE_TIME,
                0, 0, "42", payload, new RecordHeaders(), Optional.empty()));
    }
}
