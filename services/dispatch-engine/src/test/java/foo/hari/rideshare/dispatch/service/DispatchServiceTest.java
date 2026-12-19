package foo.hari.rideshare.dispatch.service;

import java.time.LocalDateTime;
import foo.hari.rideshare.dispatch.dto.RideExpiredEvent;
import foo.hari.rideshare.dispatch.dto.RideCancelledEvent;
import foo.hari.rideshare.dispatch.dto.RideDeclinedEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.dispatch.dto.RideDispatchEvent;
import foo.hari.rideshare.dispatch.dto.RideRequestedEvent;
import foo.hari.rideshare.dispatch.entity.DispatchStatus;
import foo.hari.rideshare.dispatch.entity.RideDispatch;
import foo.hari.rideshare.dispatch.repository.DriverLocationQueryRepository;
import foo.hari.rideshare.dispatch.repository.RideDispatchRepository;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DispatchServiceTest {

    @Mock
    private RideDispatchRepository rideDispatchRepository;

    @Mock
    private DriverLocationQueryRepository driverLocationQueryRepository;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @Mock
    private ObjectMapper objectMapper;

    @InjectMocks
    private DispatchService dispatchService;

    @Captor
    private ArgumentCaptor<RideDispatch> rideDispatchCaptor;

    @Captor
    private ArgumentCaptor<Message<String>> messageCaptor;

    private List<DispatchStatus> savedStatuses;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(dispatchService, "rideDispatchTopic", "driver-assigned.v1");
        ReflectionTestUtils.setField(dispatchService, "rideExpiredTopic", "ride-expired.v1");
        ReflectionTestUtils.setField(dispatchService, "rideExpiredEventType", "expired");
        ReflectionTestUtils.setField(dispatchService, "rideExpiredEventVersion", "1.0.0");
        ReflectionTestUtils.setField(dispatchService, "searchTimeoutSeconds", 300L);
        ReflectionTestUtils.setField(dispatchService, "rideDispatchEventType", "foo.hari.rideshare.dispatch.dto.RideDispatchEvent");
        ReflectionTestUtils.setField(dispatchService, "rideDispatchEventVersion", "1.0.0");

        savedStatuses = new ArrayList<>();
        lenient().when(rideDispatchRepository.save(any(RideDispatch.class))).thenAnswer(invocation -> {
            RideDispatch rideDispatch = invocation.getArgument(0);
            savedStatuses.add(rideDispatch.getStatus());
            if (rideDispatch.getId() == null) {
                rideDispatch.setId(1L);
            }
            return rideDispatch;
        });
    }

    @Test
    void handleRideRequested_whenDriverFound_marksMatchedAndPublishesEvent() throws Exception {
        RideRequestedEvent event = sampleRideRequestedEvent("79.1,43.6");
        when(driverLocationQueryRepository.findNearestDriverId(79.1, 43.6, Set.of())).thenReturn(Optional.of("driver123"));
        when(objectMapper.writeValueAsString(any(RideDispatchEvent.class))).thenReturn("{\"ok\":true}");

        dispatchService.handleRideRequested(event);

        verify(rideDispatchRepository).save(rideDispatchCaptor.capture());
        assertEquals(List.of(DispatchStatus.MATCHED), savedStatuses);
        assertEquals("driver123", rideDispatchCaptor.getValue().getDriverId());

        verify(kafkaTemplate).send(messageCaptor.capture());
        Message<String> message = messageCaptor.getValue();
        assertEquals("{\"ok\":true}", message.getPayload());
        assertEquals("driver-assigned.v1", message.getHeaders().get(KafkaHeaders.TOPIC));
        assertEquals("1", message.getHeaders().get(KafkaHeaders.KEY));
        assertEquals("foo.hari.rideshare.dispatch.dto.RideDispatchEvent", message.getHeaders().get("eventType"));
        assertEquals("1.0.0", message.getHeaders().get("eventVersion"));
    }

    @Test
    void handleRideRequested_whenNoDriverFound_keepsSearching() {
        RideRequestedEvent event = sampleRideRequestedEvent("79.1,43.6");
        when(driverLocationQueryRepository.findNearestDriverId(79.1, 43.6, Set.of())).thenReturn(Optional.empty());

        dispatchService.handleRideRequested(event);

        assertEquals(List.of(DispatchStatus.SEARCHING), savedStatuses);
        verify(kafkaTemplate, never()).send(any(Message.class));
    }

    @Test
    void handleRideRequested_whenPickupFormatInvalid_skipsLookup() {
        RideRequestedEvent event = sampleRideRequestedEvent("POINT (-79.642 43.6)");

        dispatchService.handleRideRequested(event);

        verify(driverLocationQueryRepository, never()).findNearestDriverId(anyDouble(), anyDouble(), any());
        assertEquals(List.of(DispatchStatus.SEARCHING), savedStatuses);
        verify(kafkaTemplate, never()).send(any(Message.class));
    }

    @Test
    void handleRideRequested_whenSerializationFails_throwsIllegalStateException() throws Exception {
        RideRequestedEvent event = sampleRideRequestedEvent("79.1,43.6");
        when(driverLocationQueryRepository.findNearestDriverId(79.1, 43.6, Set.of())).thenReturn(Optional.of("driver123"));
        doThrow(new JsonProcessingException("boom") { }).when(objectMapper).writeValueAsString(any(RideDispatchEvent.class));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> dispatchService.handleRideRequested(event));
        assertTrue(ex.getMessage().contains("Could not serialize RideDispatchEvent"));
        verify(kafkaTemplate, never()).send(any(Message.class));
    }

    @Test
    void handleRideDeclined_offersRideToNextDriver() throws Exception {
        RideDispatch dispatch = givenMatchedDispatch("driver123");
        when(driverLocationQueryRepository.findNearestDriverId(79.1, 43.6, Set.of("driver123")))
            .thenReturn(Optional.of("driver456"));
        when(objectMapper.writeValueAsString(any(RideDispatchEvent.class))).thenReturn("{}");

        dispatchService.handleRideDeclined(declinedBy("driver123"));

        assertEquals("driver456", dispatch.getDriverId());
        assertEquals(Set.of("driver123"), dispatch.getDeclinedDriverIds());
        assertEquals(List.of(DispatchStatus.MATCHED), savedStatuses);
        verify(kafkaTemplate).send(any(Message.class));
    }

    @Test
    void handleRideDeclined_whenNobodyIsLeft_keepsSearching() {
        RideDispatch dispatch = givenMatchedDispatch("driver123");
        when(driverLocationQueryRepository.findNearestDriverId(79.1, 43.6, Set.of("driver123")))
            .thenReturn(Optional.empty());

        dispatchService.handleRideDeclined(declinedBy("driver123"));

        assertNull(dispatch.getDriverId());
        assertEquals(DispatchStatus.SEARCHING, dispatch.getStatus());
        verify(kafkaTemplate, never()).send(any(Message.class));
    }

    @Test
    void handleRideDeclined_fromDriverWhoNoLongerHoldsTheRide_isIgnored() {
        RideDispatch dispatch = givenMatchedDispatch("driver456");

        dispatchService.handleRideDeclined(declinedBy("driver123"));

        assertEquals("driver456", dispatch.getDriverId());
        verify(rideDispatchRepository, never()).save(any());
    }

    @Test
    void handleRideDeclined_becauseDriverWasBusy_canOfferThemTheRideAgain() {
        RideDispatch dispatch = givenMatchedDispatch("driver123");
        when(driverLocationQueryRepository.findNearestDriverId(79.1, 43.6, Set.of())).thenReturn(Optional.empty());

        dispatchService.handleRideDeclined(new RideDeclinedEvent(42L, "driver123", "DRIVER_BUSY", null, null));

        assertEquals(Set.of(), dispatch.getDeclinedDriverIds());
        assertEquals(DispatchStatus.SEARCHING, dispatch.getStatus());
    }

    @Test
    void handleRideRequested_whenAlreadyKnown_isIgnored() {
        when(rideDispatchRepository.existsByTripId(42L)).thenReturn(true);

        dispatchService.handleRideRequested(sampleRideRequestedEvent("79.1,43.6"));

        verify(rideDispatchRepository, never()).save(any());
        verify(kafkaTemplate, never()).send(any(Message.class));
    }

    @Test
    void retrySearch_whenADriverTurnsUp_matchesTheRide() throws Exception {
        RideDispatch dispatch = givenSearchingSince(LocalDateTime.now().minusSeconds(60));
        when(driverLocationQueryRepository.findNearestDriverId(79.1, 43.6, Set.of())).thenReturn(Optional.of("driver123"));
        when(objectMapper.writeValueAsString(any(RideDispatchEvent.class))).thenReturn("{}");

        dispatchService.retrySearch(42L);

        assertEquals(DispatchStatus.MATCHED, dispatch.getStatus());
        assertPublishedTo("driver-assigned.v1");
    }

    @Test
    void retrySearch_beforeTheTimeout_keepsSearching() {
        RideDispatch dispatch = givenSearchingSince(LocalDateTime.now().minusSeconds(60));
        when(driverLocationQueryRepository.findNearestDriverId(79.1, 43.6, Set.of())).thenReturn(Optional.empty());

        dispatchService.retrySearch(42L);

        assertEquals(DispatchStatus.SEARCHING, dispatch.getStatus());
        verify(kafkaTemplate, never()).send(any(Message.class));
    }

    @Test
    void retrySearch_afterTheTimeout_expiresTheRide() throws Exception {
        RideDispatch dispatch = givenSearchingSince(LocalDateTime.now().minusSeconds(301));
        when(driverLocationQueryRepository.findNearestDriverId(79.1, 43.6, Set.of())).thenReturn(Optional.empty());
        when(objectMapper.writeValueAsString(any(RideExpiredEvent.class))).thenReturn("{}");

        dispatchService.retrySearch(42L);

        assertEquals(DispatchStatus.EXPIRED, dispatch.getStatus());
        assertPublishedTo("ride-expired.v1");
    }

    @Test
    void retrySearch_whenCancelledMeanwhile_doesNothing() {
        RideDispatch dispatch = givenSearchingSince(LocalDateTime.now());
        dispatch.setStatus(DispatchStatus.CANCELLED);

        dispatchService.retrySearch(42L);

        verify(driverLocationQueryRepository, never()).findNearestDriverId(anyDouble(), anyDouble(), any());
        verify(rideDispatchRepository, never()).save(any());
    }

    @Test
    void handleRideCancelled_stopsTheSearch() {
        RideDispatch dispatch = givenSearchingSince(LocalDateTime.now());

        dispatchService.handleRideCancelled(new RideCancelledEvent(42L, "user111", null));

        assertEquals(DispatchStatus.CANCELLED, dispatch.getStatus());
        verify(rideDispatchRepository).saveAndFlush(dispatch);
    }

    @Test
    void handleRideCancelled_beforeTheRequestArrives_isRemembered() {
        when(rideDispatchRepository.findForUpdate(42L)).thenReturn(Optional.empty());

        dispatchService.handleRideCancelled(new RideCancelledEvent(42L, "user111", null));

        verify(rideDispatchRepository).saveAndFlush(rideDispatchCaptor.capture());
        assertEquals(42L, rideDispatchCaptor.getValue().getTripId());
        assertEquals(DispatchStatus.CANCELLED, rideDispatchCaptor.getValue().getStatus());
    }

    private RideDispatch givenSearchingSince(LocalDateTime start) {
        RideDispatch dispatch = RideDispatch.builder()
            .id(1L).tripId(42L).riderId("user111")
            .pickupLocation("79.1,43.6").destination("79.2,43.7")
            .status(DispatchStatus.SEARCHING).searchStartedAt(start).build();
        when(rideDispatchRepository.findForUpdate(42L)).thenReturn(Optional.of(dispatch));
        return dispatch;
    }

    private void assertPublishedTo(String topic) {
        verify(kafkaTemplate).send(messageCaptor.capture());
        assertEquals(topic, messageCaptor.getValue().getHeaders().get(KafkaHeaders.TOPIC));
    }

    private RideDispatch givenMatchedDispatch(String driverId) {
        RideDispatch dispatch = RideDispatch.builder()
            .id(1L).tripId(42L).riderId("user111").driverId(driverId)
            .pickupLocation("79.1,43.6").destination("79.2,43.7")
            .status(DispatchStatus.MATCHED).build();
        when(rideDispatchRepository.findForUpdate(42L)).thenReturn(Optional.of(dispatch));
        return dispatch;
    }

    private static RideDeclinedEvent declinedBy(String driverId) {
        return new RideDeclinedEvent(42L, driverId, "DECLINED", null, null);
    }

    private RideRequestedEvent sampleRideRequestedEvent(String pickupLocation) {
        return new RideRequestedEvent(
            "evt-1",
            "ride-requested",
            "1.0.0",
            "2026-05-13T00:00:00Z",
            42L,
            "user111",
            pickupLocation,
            "79.2,43.7",
            "PENDING"
        );
    }
}
