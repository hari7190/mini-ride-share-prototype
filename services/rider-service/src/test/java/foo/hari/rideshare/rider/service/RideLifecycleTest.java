package foo.hari.rideshare.rider.service;

import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.messaging.Message;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.http.HttpStatus;
import foo.hari.rideshare.rider.entity.CancelReason;
import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.rider.entity.Ride;
import foo.hari.rideshare.rider.entity.RideStatus;
import foo.hari.rideshare.rider.repository.RideRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static foo.hari.rideshare.rider.entity.RideStatus.ACCEPTED;
import static foo.hari.rideshare.rider.entity.RideStatus.CANCELLED;
import static foo.hari.rideshare.rider.entity.RideStatus.COMPLETED;
import static foo.hari.rideshare.rider.entity.RideStatus.MATCHED;
import static foo.hari.rideshare.rider.entity.RideStatus.PENDING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RideLifecycleTest {

    private static final UUID RIDER = UUID.fromString("550e8400-e29b-41d4-a716-446655440001");
    private static final UUID DRIVER_A = UUID.fromString("550e8400-e29b-41d4-a716-44665544000a");
    private static final UUID DRIVER_B = UUID.fromString("550e8400-e29b-41d4-a716-44665544000b");

    @Mock
    private RideRepository rideRepository;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private RiderService riderService;

    @Test
    void ride_goesFromPendingToCompleted() {
        Ride ride = givenRide(PENDING, null);

        riderService.markMatched(42L, DRIVER_A.toString());
        assertRide(ride, MATCHED, DRIVER_A);
        riderService.markAccepted(42L, DRIVER_A.toString());
        assertRide(ride, ACCEPTED, DRIVER_A);
        riderService.markCompleted(42L, DRIVER_A.toString());
        assertRide(ride, COMPLETED, DRIVER_A);
    }

    @Test
    void decline_returnsRideToPending() {
        Ride ride = givenRide(MATCHED, DRIVER_A);
        riderService.markDeclined(42L, DRIVER_A.toString());
        assertRide(ride, PENDING, null);
    }

    @Test
    void decline_arrivingAfterTheNextMatch_isIgnored() {
        Ride ride = givenRide(MATCHED, DRIVER_A);
        riderService.markMatched(42L, DRIVER_B.toString());
        riderService.markDeclined(42L, DRIVER_A.toString());
        assertRide(ride, MATCHED, DRIVER_B);
    }

    @Test
    void match_arrivingAfterAccept_isIgnored() {
        Ride ride = givenRide(ACCEPTED, DRIVER_A);
        riderService.markMatched(42L, DRIVER_A.toString());
        assertRide(ride, ACCEPTED, DRIVER_A);
    }

    @Test
    void accept_arrivingAfterCompletion_isIgnored() {
        Ride ride = givenRide(COMPLETED, DRIVER_A);
        riderService.markAccepted(42L, DRIVER_A.toString());
        assertRide(ride, COMPLETED, DRIVER_A);
    }

    @Test
    void cancel_stopsTheRideAndTellsTheOtherServices() throws Exception {
        Ride ride = givenRide(ACCEPTED, DRIVER_A);
        givenSerialization();

        riderService.cancelRide(42L, RIDER.toString());

        assertRide(ride, CANCELLED, DRIVER_A);
        assertEquals(CancelReason.RIDER_CANCELLED, ride.getCancelReason());
        verify(kafkaTemplate).send(any(Message.class));
    }

    @Test
    void cancel_whenCompleted_isConflict() {
        Ride ride = givenRide(COMPLETED, DRIVER_A);
        assertCancelFails(RIDER, HttpStatus.CONFLICT);
        assertRide(ride, COMPLETED, DRIVER_A);
    }

    @Test
    void cancel_byAnotherRider_isNotFound() {
        Ride ride = givenRide(PENDING, null);
        assertCancelFails(DRIVER_A, HttpStatus.NOT_FOUND);
        assertRide(ride, PENDING, null);
    }

    @Test
    void match_arrivingAfterCancel_repeatsTheCancellationToFreeTheDriver() throws Exception {
        Ride ride = givenRide(CANCELLED, null);
        givenSerialization();

        riderService.markMatched(42L, DRIVER_A.toString());

        assertRide(ride, CANCELLED, null);
        verify(kafkaTemplate).send(any(Message.class));
    }

    @Test
    void expiry_cancelsAWaitingRide() {
        Ride ride = givenRide(PENDING, null);
        riderService.markExpired(42L);
        assertRide(ride, CANCELLED, null);
        assertEquals(CancelReason.NO_DRIVER_AVAILABLE, ride.getCancelReason());
    }

    @Test
    void expiry_arrivingBeforeTheLastDecline_stillCancels() {
        Ride ride = givenRide(MATCHED, DRIVER_A);
        riderService.markExpired(42L);
        riderService.markDeclined(42L, DRIVER_A.toString());
        assertRide(ride, CANCELLED, null);
    }

    @Test
    void expiry_ofAnAcceptedRide_isIgnored() {
        Ride ride = givenRide(ACCEPTED, DRIVER_A);
        riderService.markExpired(42L);
        assertRide(ride, ACCEPTED, DRIVER_A);
    }

    private void givenSerialization() throws Exception {
        ReflectionTestUtils.setField(riderService, "rideCancelledTopic", "ride-cancelled.v1");
        when(objectMapper.writeValueAsString(any())).thenReturn("{}");
    }

    private void assertCancelFails(UUID riderId, HttpStatus expected) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> riderService.cancelRide(42L, riderId.toString()));
        assertEquals(expected, ex.getStatusCode());
        verify(kafkaTemplate, never()).send(any(Message.class));
    }

    @Test
    void unknownRide_throws() {
        when(rideRepository.findForUpdate(42L)).thenReturn(Optional.empty());
        assertThrows(IllegalStateException.class, () -> riderService.markMatched(42L, DRIVER_A.toString()));
    }

    private Ride givenRide(RideStatus status, UUID driverId) {
        Ride ride = Ride.builder().id(42L).riderId(RIDER).status(status).driverId(driverId).build();
        when(rideRepository.findForUpdate(42L)).thenReturn(Optional.of(ride));
        return ride;
    }

    private static void assertRide(Ride ride, RideStatus status, UUID driverId) {
        assertEquals(status, ride.getStatus());
        assertEquals(driverId, ride.getDriverId());
    }
}
