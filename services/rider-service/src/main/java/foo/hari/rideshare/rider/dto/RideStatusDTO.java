package foo.hari.rideshare.rider.dto;

import foo.hari.rideshare.rider.entity.RideStatus;

import java.util.UUID;

/** driverId is null until a driver is matched. */
public record RideStatusDTO(Long rideId, RideStatus status, UUID driverId) { }
