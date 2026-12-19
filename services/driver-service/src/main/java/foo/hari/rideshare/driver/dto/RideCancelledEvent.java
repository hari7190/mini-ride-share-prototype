package foo.hari.rideshare.driver.dto;

import java.time.LocalDateTime;

public record RideCancelledEvent(
    Long tripId,
    String riderId,
    LocalDateTime cancelledAt
) {}
