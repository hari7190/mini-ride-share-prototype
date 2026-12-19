package foo.hari.rideshare.rider.dto;

import java.time.LocalDateTime;

public record RideExpiredEventDTO(
        Long tripId,
        String riderId,
        LocalDateTime expiredAt
) { }
