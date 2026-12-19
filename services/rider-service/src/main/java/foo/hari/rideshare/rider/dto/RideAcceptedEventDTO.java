package foo.hari.rideshare.rider.dto;

import java.time.LocalDateTime;

public record RideAcceptedEventDTO(
        Long tripId,
        String driverId,
        LocalDateTime acceptedAt
) { }
