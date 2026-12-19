package foo.hari.rideshare.rider.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.rider.service.RiderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Payloads are written out as the other services send them, so a contract change shows up here. */
@ExtendWith(MockitoExtension.class)
class RideUpdateHandlerTest {

    private static final String DRIVER = "550e8400-e29b-41d4-a716-446655440009";
    private static final String AT = "[2026,5,17,12,0]";

    @Mock
    private RiderService riderService;

    private RideUpdateHandler handler;

    @BeforeEach
    void setUp() {
        handler = new RideUpdateHandler(new ObjectMapper().findAndRegisterModules(), riderService);
    }

    @Test
    void onDriverAssigned_marksMatched() {
        handler.onDriverAssigned("{\"tripId\":42,\"riderId\":\"r\",\"driverId\":\"" + DRIVER
                + "\",\"pickupLocation\":\"-79.38,43.65\",\"destination\":\"-79.40,43.70\",\"createdAt\":" + AT + ",\"updatedAt\":" + AT + "}");
        verify(riderService).markMatched(42L, DRIVER);
    }

    @Test
    void onRideDeclined_marksDeclined() {
        handler.onRideDeclined("{\"tripId\":42,\"driverId\":\"" + DRIVER
                + "\",\"status\":\"DECLINED\",\"declinedAt\":" + AT + ",\"occurredAt\":" + AT + "}");
        verify(riderService).markDeclined(42L, DRIVER);
    }

    @Test
    void onRideAccepted_marksAccepted() {
        handler.onRideAccepted("{\"tripId\":42,\"driverId\":\"" + DRIVER + "\",\"acceptedAt\":" + AT + "}");
        verify(riderService).markAccepted(42L, DRIVER);
    }

    @Test
    void onRideCompleted_marksCompleted() {
        handler.onRideCompleted("{\"tripId\":42,\"driverId\":\"" + DRIVER + "\",\"completedAt\":" + AT + "}");
        verify(riderService).markCompleted(42L, DRIVER);
    }

    @Test
    void onRideExpired_marksExpired() {
        handler.onRideExpired("{\"tripId\":42,\"riderId\":\"r\",\"expiredAt\":" + AT + "}");
        verify(riderService).markExpired(42L);
    }

    @Test
    void invalidPayload_isLoggedAndSkipped() {
        assertDoesNotThrow(() -> handler.onDriverAssigned("not-json"));
        verifyNoInteractions(riderService);
    }

    @Test
    void failedUpdate_doesNotStopTheListener() {
        doThrow(new IllegalStateException("Ride not found")).when(riderService).markCompleted(42L, DRIVER);
        assertDoesNotThrow(() -> handler.onRideCompleted("{\"tripId\":42,\"driverId\":\"" + DRIVER + "\"}"));
    }
}
