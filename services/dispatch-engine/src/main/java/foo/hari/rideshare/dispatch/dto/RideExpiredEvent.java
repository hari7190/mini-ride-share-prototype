package foo.hari.rideshare.dispatch.dto;

import java.time.LocalDateTime;

public record RideExpiredEvent(
        Long tripId,
        String riderId,
        LocalDateTime expiredAt
) {
}
