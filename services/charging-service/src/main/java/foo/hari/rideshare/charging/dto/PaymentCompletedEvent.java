package foo.hari.rideshare.charging.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentCompletedEvent(
    String paymentId,
    Long rideId,
    BigDecimal amount,
    String currency,
    String gatewayReference,
    Instant settledAt
) {}
