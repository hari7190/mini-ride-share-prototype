package foo.hari.rideshare.rider.dto;

import java.time.LocalDateTime;

public record RideCompletedEventDTO(
        Long tripId,
        String driverId,
        LocalDateTime completedAt
) { }
