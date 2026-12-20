package foo.hari.rideshare.payment.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import foo.hari.rideshare.payment.config.PricingProperties;
import foo.hari.rideshare.payment.dto.CompletedRide;
import foo.hari.rideshare.payment.entity.Payment;
import foo.hari.rideshare.payment.entity.PaymentStatus;
import foo.hari.rideshare.payment.repository.PaymentRepository;
import foo.hari.rideshare.payment.repository.RideQueryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.Message;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class PaymentServiceTest {

    private static final UUID RIDER = UUID.fromString("550e8400-e29b-41d4-a716-446655440001");
    private static final UUID DRIVER = UUID.fromString("550e8400-e29b-41d4-a716-446655440009");
    private static final Instant COMPLETED_AT = Instant.parse("2026-12-19T22:00:00Z");

    private final RideQueryRepository rides = mock(RideQueryRepository.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final ObjectMapper objectMapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();
    private final PricingProperties pricing = new PricingProperties("CAD", new BigDecimal("3.00"),
            new BigDecimal("1.50"), BigDecimal.ONE, new BigDecimal("75"),
            List.of(new PricingProperties.Tax("HST", new BigDecimal("13"))));
    private final PaymentService service = new PaymentService(
            rides, payments, new FareCalculator(pricing), pricing, kafka, objectMapper);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "paymentPendingTopic", "payment-pending.v1");
        ReflectionTestUtils.setField(service, "paymentPendingEventType", "type");
        ReflectionTestUtils.setField(service, "paymentPendingEventVersion", "1.0.0");
        when(payments.insert(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(kafka.send(any(Message.class))).thenReturn(CompletableFuture.completedFuture(null));
    }

    @Test
    void completedRide_savesAPendingPaymentAndPublishesIt() throws Exception {
        Payment payment = createPayment();

        assertEquals(PaymentStatus.PENDING, payment.status());
        assertEquals(new Payment.Person(RIDER.toString(), "alice"), payment.rider());
        assertEquals(new Payment.Person(DRIVER.toString(), "bob"), payment.driver());
        assertEquals(new Payment.Location(-79.38, 43.65), payment.pickup());
        assertEquals(new Payment.Location(-79.41, 43.69), payment.destination());
        assertEquals(new BigDecimal("5.000"), payment.distanceKm());
        assertEquals(new BigDecimal("11.87"), payment.total());
        assertEquals(COMPLETED_AT, payment.completedAt());

        ArgumentCaptor<Message<String>> sent = ArgumentCaptor.forClass(Message.class);
        verify(kafka).send(sent.capture());
        assertEquals("payment-pending.v1", sent.getValue().getHeaders().get(KafkaHeaders.TOPIC));
        JsonNode event = objectMapper.readTree(sent.getValue().getPayload());
        assertEquals(payment.id(), event.get("paymentId").asText());
        assertEquals(42, event.get("rideId").asLong());
        assertEquals(new BigDecimal("11.87"), event.get("total").decimalValue());
    }

    @Test
    void repeatedEvent_keepsTheFirstPaymentAndPublishesAgain() {
        Payment payment = createPayment();
        when(payments.findByRideId(42L)).thenReturn(Optional.of(payment));

        service.handleRideCompleted(42L, DRIVER, COMPLETED_AT);

        verify(payments).insert(any(Payment.class)); // only the first time
        verify(kafka, org.mockito.Mockito.times(2)).send(any(Message.class));
    }

    @Test
    void failedPublish_isReportedSoThatTheEventIsRetried() {
        when(rides.findRide(42L, DRIVER)).thenReturn(Optional.of(ride()));
        when(kafka.send(any(Message.class))).thenReturn(CompletableFuture.failedFuture(new IllegalStateException("down")));
        assertThrows(KafkaException.class, () -> service.handleRideCompleted(42L, DRIVER, COMPLETED_AT));
    }

    @Test
    void missingRide_isSkipped() {
        service.handleRideCompleted(42L, DRIVER, COMPLETED_AT);
        verify(payments, never()).insert(any(Payment.class));
        verifyNoInteractions(kafka);
    }

    @Test
    void onlyTheRiderAndAdminsCanSeeAPayment() {
        Payment payment = createPayment();
        when(payments.findByRideId(42L)).thenReturn(Optional.of(payment));
        UUID admin = UUID.randomUUID();
        when(rides.isAdmin(admin)).thenReturn(true);

        assertEquals(Optional.of(payment), service.findForUser(42L, RIDER));
        assertEquals(Optional.of(payment), service.findForUser(42L, admin));
        assertEquals(Optional.empty(), service.findForUser(42L, DRIVER));
    }

    private Payment createPayment() {
        when(rides.findRide(42L, DRIVER)).thenReturn(Optional.of(ride()));
        service.handleRideCompleted(42L, DRIVER, COMPLETED_AT);
        ArgumentCaptor<Payment> saved = ArgumentCaptor.forClass(Payment.class);
        verify(payments).insert(saved.capture());
        return saved.getValue();
    }

    private static CompletedRide ride() {
        return new CompletedRide(42L, RIDER.toString(), "alice", DRIVER.toString(), "bob",
                -79.38, 43.65, -79.41, 43.69, 4.99999);
    }
}
