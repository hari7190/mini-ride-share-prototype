package foo.hari.rideshare.driver.dto;

import java.time.LocalDateTime;

public record RideCompletedEvent(
    Long tripId,
    String driverId,
    LocalDateTime completedAt
) {}
