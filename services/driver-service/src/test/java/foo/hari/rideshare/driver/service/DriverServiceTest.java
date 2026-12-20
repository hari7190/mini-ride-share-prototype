package foo.hari.rideshare.driver.service;

import foo.hari.rideshare.driver.dto.RideDeclinedEvent;
import foo.hari.rideshare.driver.dto.RideCancelledEvent;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.junit.jupiter.api.function.Executable;
import java.math.BigInteger;
import foo.hari.rideshare.driver.entity.RideStatus;
import foo.hari.rideshare.driver.dto.RideDTO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.driver.dto.RideDispatchEvent;
import foo.hari.rideshare.driver.dto.UserCreatedEvent;
import foo.hari.rideshare.driver.entity.Driver;
import foo.hari.rideshare.driver.entity.DriverStatus;
import foo.hari.rideshare.driver.repository.DriverRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.Message;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DriverServiceTest {

    private static final UUID DRIVER_ID =
            UUID.fromString("550e8400-e29b-41d4-a716-446655440009");
    private static final UUID EXISTING_USER_ID =
            UUID.fromString("550e8400-e29b-41d4-a716-446655440001");
    private static final UUID NEW_USER_ID =
            UUID.fromString("550e8400-e29b-41d4-a716-446655440002");

    @Mock
    private DriverRepository driverRepository;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private DriverService driverService;

    @Captor
    private ArgumentCaptor<Driver> driverCaptor;

    @Captor
    private ArgumentCaptor<Message<String>> messageCaptor;

    @BeforeEach
    void setUp() {
        for (String event : new String[] {"rideAccepted", "driverDeclined", "rideCompleted"}) {
            ReflectionTestUtils.setField(driverService, event + "Topic", event + "-topic");
            ReflectionTestUtils.setField(driverService, event + "EventType", event);
            ReflectionTestUtils.setField(driverService, event + "EventVersion", "1.0.0");
        }
    }

    @Test
    void handleDriverAssigned_marksDriverBusyAndWaitsForAcceptance() {
        Driver driver = givenDriver(DriverStatus.ONLINE, null, null);

        driverService.handleDriverAssigned(sampleDispatchEvent());

        assertDriver(driver, DriverStatus.BUSY, 42, RideStatus.MATCHED);
        verify(kafkaTemplate, never()).send(any(Message.class));
    }

    @Test
    void handleDriverAssigned_whenRideWasAlreadyCancelled_keepsDriverFree() {
        Driver driver = givenDriver(DriverStatus.ONLINE, null, null);
        when(driverRepository.findRideStatusForShare(42L)).thenReturn(Optional.of("CANCELLED"));

        driverService.handleDriverAssigned(sampleDispatchEvent());

        assertDriver(driver, DriverStatus.ONLINE, null, null);
        verify(driverRepository, never()).save(any());
    }

    @Test
    void handleDriverAssigned_whenRepeatedForSameTrip_keepsAcceptedStatus() {
        Driver driver = givenDriver(DriverStatus.BUSY, 42, RideStatus.ACCEPTED);

        driverService.handleDriverAssigned(sampleDispatchEvent());

        assertDriver(driver, DriverStatus.BUSY, 42, RideStatus.ACCEPTED);
        verify(kafkaTemplate, never()).send(any(Message.class));
    }

    @Test
    void handleDriverAssigned_whenBusyWithAnotherTrip_handsTheNewTripBack() throws Exception {
        Driver driver = givenDriver(DriverStatus.BUSY, 7, RideStatus.ACCEPTED);
        givenSerialization();

        driverService.handleDriverAssigned(sampleDispatchEvent());

        assertDriver(driver, DriverStatus.BUSY, 7, RideStatus.ACCEPTED);
        assertPublished("driverDeclined", "42");
        verify(objectMapper).writeValueAsString(
                argThat(event -> ((RideDeclinedEvent) event).status() == RideStatus.DRIVER_BUSY));
    }

    @Test
    void handleDriverAssigned_whenDriverNotFound_throws() {
        when(driverRepository.findForUpdate(DRIVER_ID)).thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class, () -> driverService.handleDriverAssigned(sampleDispatchEvent()));
        verify(driverRepository, never()).save(any());
    }

    @Test
    void acceptRide_marksAcceptedAndPublishes() throws Exception {
        Driver driver = givenDriver(DriverStatus.BUSY, 42, RideStatus.MATCHED);
        givenSerialization();

        driverService.acceptRide(DRIVER_ID.toString());

        assertDriver(driver, DriverStatus.BUSY, 42, RideStatus.ACCEPTED);
        assertPublished("rideAccepted", "42");
    }

    @Test
    void acceptRide_withoutWaitingRide_isConflict() {
        givenDriver(DriverStatus.ONLINE, null, null);
        assertConflict(() -> driverService.acceptRide(DRIVER_ID.toString()));
    }

    @Test
    void acceptRide_twice_isConflict() {
        givenDriver(DriverStatus.BUSY, 42, RideStatus.ACCEPTED);
        assertConflict(() -> driverService.acceptRide(DRIVER_ID.toString()));
    }

    @Test
    void acceptRide_whenSerializationFails_throwsIllegalStateException() throws Exception {
        givenDriver(DriverStatus.BUSY, 42, RideStatus.MATCHED);
        doThrow(new JsonProcessingException("boom") { }).when(objectMapper).writeValueAsString(any());

        assertThrows(IllegalStateException.class, () -> driverService.acceptRide(DRIVER_ID.toString()));
        verify(kafkaTemplate, never()).send(any(Message.class));
    }

    @Test
    void declineRide_freesDriverForOtherRidesAndPublishes() throws Exception {
        Driver driver = givenDriver(DriverStatus.BUSY, 42, RideStatus.MATCHED);
        givenSerialization();

        driverService.declineRide(DRIVER_ID.toString(), ride(42));

        assertDriver(driver, DriverStatus.ONLINE, null, null);
        assertPublished("driverDeclined", "42");
    }

    @Test
    void declineRide_forAnotherRide_isConflict() {
        givenDriver(DriverStatus.BUSY, 42, RideStatus.MATCHED);
        assertConflict(() -> driverService.declineRide(DRIVER_ID.toString(), ride(99)));
    }

    @Test
    void declineRide_afterAccepting_isConflict() {
        givenDriver(DriverStatus.BUSY, 42, RideStatus.ACCEPTED);
        assertConflict(() -> driverService.declineRide(DRIVER_ID.toString(), ride(42)));
    }

    @Test
    void rideFinish_freesDriverAndPublishes() throws Exception {
        Driver driver = givenDriver(DriverStatus.BUSY, 42, RideStatus.ACCEPTED);
        givenSerialization();

        driverService.rideFinish(DRIVER_ID.toString());

        assertDriver(driver, DriverStatus.ONLINE, null, null);
        assertPublished("rideCompleted", "42");
    }

    @Test
    void rideFinish_beforeAccepting_isConflict() {
        givenDriver(DriverStatus.BUSY, 42, RideStatus.MATCHED);
        assertConflict(() -> driverService.rideFinish(DRIVER_ID.toString()));
    }

    @Test
    void fetchRide_whenIdle_isEmpty() {
        when(driverRepository.findById(DRIVER_ID)).thenReturn(Optional.of(
                Driver.builder().driverId(DRIVER_ID).status(DriverStatus.ONLINE).build()));

        assertTrue(driverService.fetchRide(DRIVER_ID.toString()).isEmpty());
    }

    @Test
    void handleRideCancelled_freesTheDriver() {
        Driver driver = Driver.builder().driverId(DRIVER_ID).status(DriverStatus.BUSY)
                .currentTripId(BigInteger.valueOf(42)).currentTripStatus(RideStatus.ACCEPTED).build();
        when(driverRepository.findByTripForUpdate(BigInteger.valueOf(42))).thenReturn(Optional.of(driver));

        driverService.handleRideCancelled(new RideCancelledEvent(42L, "rider-1", null));

        assertDriver(driver, DriverStatus.ONLINE, null, null);
    }

    @Test
    void handleRideCancelled_whenNobodyHoldsTheRide_doesNothing() {
        when(driverRepository.findByTripForUpdate(BigInteger.valueOf(42))).thenReturn(Optional.empty());

        driverService.handleRideCancelled(new RideCancelledEvent(42L, "rider-1", null));

        verify(driverRepository, never()).save(any());
    }

    private Driver givenDriver(DriverStatus status, Integer tripId, RideStatus tripStatus) {
        Driver driver = Driver.builder()
                .driverId(DRIVER_ID)
                .status(status)
                .currentTripId(tripId == null ? null : BigInteger.valueOf(tripId))
                .currentTripStatus(tripStatus)
                .build();
        when(driverRepository.findForUpdate(DRIVER_ID)).thenReturn(Optional.of(driver));
        return driver;
    }

    private void givenSerialization() throws Exception {
        when(objectMapper.writeValueAsString(any())).thenReturn("{}");
    }

    private static RideDTO ride(int rideId) {
        return new RideDTO(BigInteger.valueOf(rideId), RideStatus.DECLINED);
    }

    private static void assertDriver(Driver driver, DriverStatus status, Integer tripId, RideStatus tripStatus) {
        assertEquals(status, driver.getStatus());
        assertEquals(tripId == null ? null : BigInteger.valueOf(tripId), driver.getCurrentTripId());
        assertEquals(tripStatus, driver.getCurrentTripStatus());
    }

    private void assertPublished(String event, String key) {
        verify(kafkaTemplate).send(messageCaptor.capture());
        Message<String> message = messageCaptor.getValue();
        assertEquals(event + "-topic", message.getHeaders().get(KafkaHeaders.TOPIC));
        assertEquals(key, message.getHeaders().get(KafkaHeaders.KEY));
        assertEquals(event, message.getHeaders().get("eventType"));
        assertEquals("1.0.0", message.getHeaders().get("eventVersion"));
    }

    private void assertConflict(Executable action) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(driverRepository, never()).save(any());
        verify(kafkaTemplate, never()).send(any(Message.class));
    }

    @Test
    void handleUserCreated_whenDriverExists_doesNotCreateNewDriver() {
        UserCreatedEvent event = sampleUserCreatedEvent(EXISTING_USER_ID);
        Driver existing = Driver.builder()
                .driverId(EXISTING_USER_ID)
                .name("existing")
                .status(DriverStatus.BUSY)
                .build();
        when(driverRepository.findById(EXISTING_USER_ID)).thenReturn(Optional.of(existing));

        driverService.handleUserCreated(event);

        verify(driverRepository, never()).save(any());
    }

    @Test
    void handleUserCreated_whenDriverMissing_createsOnlineDriver() {
        UserCreatedEvent event = sampleUserCreatedEvent(NEW_USER_ID);
        when(driverRepository.findById(NEW_USER_ID)).thenReturn(Optional.empty());
        when(driverRepository.save(any(Driver.class))).thenAnswer(invocation -> invocation.getArgument(0));

        driverService.handleUserCreated(event);

        verify(driverRepository).save(driverCaptor.capture());
        Driver created = driverCaptor.getValue();
        assertEquals(NEW_USER_ID, created.getDriverId());
        assertEquals("alice", created.getName());
        assertEquals(DriverStatus.ONLINE, created.getStatus());
    }

    @Test
    void handleUserCreated_whenUserIsRider_doesNotCreateDriver() {
        LocalDateTime now = LocalDateTime.of(2026, 5, 17, 12, 0);

        driverService.handleUserCreated(
                new UserCreatedEvent(NEW_USER_ID.toString(), "rita", "RIDER", now, now));

        verify(driverRepository, never()).findById(any());
        verify(driverRepository, never()).save(any());
    }

    private RideDispatchEvent sampleDispatchEvent() {
        LocalDateTime now = LocalDateTime.of(2026, 5, 17, 12, 0);
        return new RideDispatchEvent(
                42L,
                "rider-1",
                DRIVER_ID.toString(),
                "-79.38,43.65",
                "-79.40,43.70",
                now,
                now
        );
    }

    private UserCreatedEvent sampleUserCreatedEvent(UUID userId) {
        LocalDateTime now = LocalDateTime.of(2026, 5, 17, 12, 0);
        return new UserCreatedEvent(userId.toString(), "alice", "DRIVER", now, now);
    }

    @Test
    void handleDriverAssigned_whenOffline_handsTheRideBack() throws Exception {
        Driver driver = givenDriver(DriverStatus.OFFLINE, null, null);
        when(objectMapper.writeValueAsString(any())).thenReturn("{}");

        driverService.handleDriverAssigned(sampleDispatchEvent());

        assertDriver(driver, DriverStatus.OFFLINE, null, null);
        assertPublished("driverDeclined", "42");
    }

    @Test
    void goOffline_stopsOffers_andGoOnlineResumesThem() {
        Driver driver = givenDriver(DriverStatus.ONLINE, null, null);

        driverService.goOffline(DRIVER_ID.toString());
        assertDriver(driver, DriverStatus.OFFLINE, null, null);

        driverService.goOnline(DRIVER_ID.toString());
        assertDriver(driver, DriverStatus.ONLINE, null, null);
    }

    @Test
    void goOffline_withARide_isRefused() {
        Driver driver = givenDriver(DriverStatus.BUSY, 42, RideStatus.ACCEPTED);

        assertThrows(ResponseStatusException.class, () -> driverService.goOffline(DRIVER_ID.toString()));

        assertDriver(driver, DriverStatus.BUSY, 42, RideStatus.ACCEPTED);
    }

    @Test
    void goOnline_withARide_keepsTheRide() {
        Driver driver = givenDriver(DriverStatus.BUSY, 42, RideStatus.ACCEPTED);

        driverService.goOnline(DRIVER_ID.toString());

        assertDriver(driver, DriverStatus.BUSY, 42, RideStatus.ACCEPTED);
    }
}
