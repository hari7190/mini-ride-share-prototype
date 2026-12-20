package foo.hari.rideshare.payment.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/** Covers both payment completed and payment failed. Only a failure has a reason. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PaymentSettledEvent(String paymentId, String gatewayReference, String reason, Instant settledAt) {}
