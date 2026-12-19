package foo.hari.rideshare.driver.dto;

import java.time.LocalDateTime;

public record RideAcceptedEvent(
    Long tripId,
    String driverId,
    LocalDateTime acceptedAt
) {}
