package foo.hari.rideshare.rider.dto;

import java.time.LocalDateTime;

public record RideCancelledEvent(
        Long tripId,
        String riderId,
        LocalDateTime cancelledAt
) { }
