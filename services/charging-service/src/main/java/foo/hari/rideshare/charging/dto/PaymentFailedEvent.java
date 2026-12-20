package foo.hari.rideshare.charging.dto;

import java.time.Instant;

public record PaymentFailedEvent(
    String paymentId,
    Long rideId,
    String reason,
    String gatewayReference,
    Instant settledAt
) {}
