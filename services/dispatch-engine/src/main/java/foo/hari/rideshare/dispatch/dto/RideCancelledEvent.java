package foo.hari.rideshare.dispatch.dto;

import java.time.LocalDateTime;

public record RideCancelledEvent(
        Long tripId,
        String riderId,
        LocalDateTime cancelledAt
) {
}
