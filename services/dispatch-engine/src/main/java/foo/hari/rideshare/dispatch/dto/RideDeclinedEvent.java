package foo.hari.rideshare.dispatch.dto;

import java.time.LocalDateTime;

public record RideDeclinedEvent(
        Long tripId,
        String driverId,
        String status,
        LocalDateTime declinedAt,
        LocalDateTime occurredAt
) {
}
