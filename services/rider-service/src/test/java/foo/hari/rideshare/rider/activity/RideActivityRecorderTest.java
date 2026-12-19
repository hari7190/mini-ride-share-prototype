package foo.hari.rideshare.rider.activity;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class RideActivityRecorderTest {

    private static final UUID RIDER = UUID.fromString("550e8400-e29b-41d4-a716-446655440001");
    private static final UUID DRIVER = UUID.fromString("550e8400-e29b-41d4-a716-446655440009");

    private final RideActivityRepository repository = mock(RideActivityRepository.class);
    private final RideActivityRecorder recorder = new RideActivityRecorder(repository, new ObjectMapper(),
            "users", "requests", "assigned", "declined", "accepted", "completed", "cancelled", "expired");

    @ParameterizedTest
    @CsvSource({
            "assigned,  MATCHED,     DRIVER_MATCHED",
            "declined,  DECLINED,    DRIVER_DECLINED",
            "declined,  DRIVER_BUSY, DRIVER_UNAVAILABLE",
            "accepted,  '',          RIDE_ACCEPTED",
            "completed, '',          RIDE_COMPLETED"
    })
    void driverEvents_areRecordedByType(String topic, String status, String expectedType) {
        send(topic, "{\"tripId\":42,\"driverId\":\"" + DRIVER + "\",\"status\":\"" + status + "\"}");
        verifyRecorded(topic, expectedType, 42L, null, DRIVER);
    }

    @ParameterizedTest
    @CsvSource({"requests, RIDE_REQUESTED", "cancelled, RIDE_CANCELLED", "expired, RIDE_EXPIRED"})
    void riderEvents_areRecordedByType(String topic, String expectedType) {
        send(topic, "{\"tripId\":42,\"riderId\":\"" + RIDER + "\"}");
        verifyRecorded(topic, expectedType, 42L, RIDER, null);
    }

    @Test
    void repeatedCancellation_isRecordedOnce() {
        when(repository.existsByTripIdAndType(42L, "RIDE_CANCELLED")).thenReturn(true);
        send("cancelled", "{\"tripId\":42,\"riderId\":\"" + RIDER + "\"}");
        verify(repository).existsByTripIdAndType(42L, "RIDE_CANCELLED");
        verifyNoMoreInteractions(repository);
    }

    @Test
    void registrations_areRecordedForRidersAndDriversOnly() {
        send("users", "{\"userId\":\"" + DRIVER + "\",\"role\":\"DRIVER\"}");
        send("users", "{\"userId\":\"" + RIDER + "\",\"role\":\"ADMIN\"}");
        verifyRecorded("users", "USER_REGISTERED", null, null, DRIVER);
        verifyNoMoreInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "{}", "{\"tripId\":42,\"driverId\":\"nobody\"}"})
    void unreadableEvents_areSkipped(String payload) {
        send("accepted", payload);
        verifyNoInteractions(repository);
    }

    private void send(String topic, String payload) {
        recorder.onEvent(new ConsumerRecord<>(topic, 0, 5L, 1000L, TimestampType.CREATE_TIME,
                0, 0, "42", payload, new RecordHeaders(), Optional.empty()));
    }

    private void verifyRecorded(String topic, String type, Long tripId, UUID riderId, UUID driverId) {
        verify(repository).record(topic, 0, 5L, Instant.ofEpochMilli(1000), type, tripId, riderId, driverId);
    }
}
