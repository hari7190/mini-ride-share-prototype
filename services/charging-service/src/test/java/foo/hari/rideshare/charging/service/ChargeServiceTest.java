package foo.hari.rideshare.charging.service;

import foo.hari.rideshare.charging.entity.Charge;
import foo.hari.rideshare.charging.entity.ChargeStatus;
import foo.hari.rideshare.charging.gateway.GatewayResult;
import foo.hari.rideshare.charging.gateway.GatewayUnavailableException;
import foo.hari.rideshare.charging.gateway.PaymentGateway;
import foo.hari.rideshare.charging.repository.ChargeRepository;
import foo.hari.rideshare.charging.repository.PaymentQueryRepository;
import foo.hari.rideshare.charging.repository.PaymentQueryRepository.PendingPayment;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.KafkaException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ChargeServiceTest {

    private static final BigDecimal AMOUNT = new BigDecimal("11.87");

    private final PaymentQueryRepository payments = mock(PaymentQueryRepository.class);
    private final ChargeRepository charges = mock(ChargeRepository.class);
    private final PaymentGateway gateway = mock(PaymentGateway.class);
    private final ChargeResultPublisher publisher = mock(ChargeResultPublisher.class);
    private final ChargeService service = new ChargeService(
            payments, charges, gateway, publisher, Duration.ofSeconds(5), Duration.ofMinutes(5));

    @Test
    void pendingPayment_isRecordedWithItsOwnAmountAndNotChargedYet() {
        when(payments.findPending("p1")).thenReturn(Optional.of(new PendingPayment("p1", 42L, AMOUNT, "CAD")));

        service.handlePaymentPending("p1");

        ArgumentCaptor<Charge> created = ArgumentCaptor.forClass(Charge.class);
        verify(charges).create(created.capture());
        assertEquals("p1", created.getValue().getPaymentId());
        assertEquals(AMOUNT, created.getValue().getAmount());
        assertEquals(ChargeStatus.PENDING, created.getValue().getStatus());
        verifyNoInteractions(gateway);
    }

    @Test
    void settledOrMissingPayment_isSkipped() {
        when(payments.findPending("p1")).thenReturn(Optional.empty());
        service.handlePaymentPending("p1");
        verifyNoInteractions(charges, gateway);
    }

    @Test
    void success_isSavedPublishedAndClosed() {
        Charge charge = due(ChargeStatus.PENDING, 1);
        when(gateway.charge("p1", AMOUNT, "CAD")).thenReturn(new GatewayResult(true, "ch_1", null));

        assertTrue(service.processNext());

        assertEquals(ChargeStatus.SUCCEEDED, charge.getStatus());
        assertEquals("ch_1", charge.getGatewayReference());
        verify(publisher).publish(charge);
        assertTrue(charge.isResultPublished());
    }

    @Test
    void decline_isFinal() {
        Charge charge = due(ChargeStatus.PENDING, 1);
        when(gateway.charge("p1", AMOUNT, "CAD")).thenReturn(new GatewayResult(false, "ch_1", "card_declined"));

        service.processNext();

        assertEquals(ChargeStatus.DECLINED, charge.getStatus());
        assertEquals("card_declined", charge.getDeclineReason());
        assertTrue(charge.isResultPublished());
    }

    @Test
    void unclearAnswer_keepsTheChargePendingAndTriesAgainLater() {
        Charge charge = due(ChargeStatus.PENDING, 3);
        when(gateway.charge("p1", AMOUNT, "CAD")).thenThrow(new GatewayUnavailableException("timeout", null));
        Instant before = Instant.now();

        service.processNext();

        assertEquals(ChargeStatus.PENDING, charge.getStatus());
        assertFalse(charge.isResultPublished());
        assertFalse(charge.getNextAttemptAt().isBefore(before.plusSeconds(20)));
        verify(publisher, never()).publish(any());
    }

    @Test
    void unpublishedResult_isPublishedAgainWithoutChargingAgain() {
        Charge charge = due(ChargeStatus.PENDING, 1);
        when(gateway.charge("p1", AMOUNT, "CAD")).thenReturn(new GatewayResult(true, "ch_1", null));
        doThrow(new KafkaException("down")).doNothing().when(publisher).publish(charge);

        service.processNext();
        assertEquals(ChargeStatus.SUCCEEDED, charge.getStatus());
        assertFalse(charge.isResultPublished());

        service.processNext();
        assertTrue(charge.isResultPublished());
        verify(gateway).charge("p1", AMOUNT, "CAD"); // once
    }

    @Test
    void nothingDue() {
        when(charges.claimDue(any(), any())).thenReturn(Optional.empty());
        assertFalse(service.processNext());
    }

    @Test
    void retryDelay_doublesUpToTheMaximum() {
        assertEquals(Duration.ofSeconds(5), service.retryDelay(1));
        assertEquals(Duration.ofSeconds(10), service.retryDelay(2));
        assertEquals(Duration.ofSeconds(160), service.retryDelay(6));
        assertEquals(Duration.ofMinutes(5), service.retryDelay(7));
        assertEquals(Duration.ofMinutes(5), service.retryDelay(1_000_000));
    }

    private Charge due(ChargeStatus status, int attempts) {
        Charge charge = Charge.builder().paymentId("p1").rideId(42L).amount(AMOUNT).currency("CAD")
                .status(status).attempts(attempts).nextAttemptAt(Instant.now()).build();
        when(charges.claimDue(any(), any())).thenReturn(Optional.of(charge));
        return charge;
    }
}
