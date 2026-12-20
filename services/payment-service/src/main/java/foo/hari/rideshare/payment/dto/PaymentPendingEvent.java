package foo.hari.rideshare.payment.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Asks for a payment to be charged. Can be sent more than once for the same payment, so the
 * consumer should use the paymentId as its idempotency key with the payment gateway.
 */
public record PaymentPendingEvent(
    String paymentId,
    Long rideId,
    String riderId,
    String driverId,
    BigDecimal total,
    String currency,
    Instant createdAt
) {}
