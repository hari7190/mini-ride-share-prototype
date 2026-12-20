package foo.hari.rideshare.charging.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Only says which payment to charge. The amount comes from the payment itself. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PaymentPendingEvent(String paymentId) {}
