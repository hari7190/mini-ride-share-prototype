package foo.hari.rideshare.payment.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RideCompletedEvent(Long tripId, String driverId) {}
