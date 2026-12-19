package foo.hari.rideshare.rider.dto;

import foo.hari.rideshare.rider.entity.CancelReason;
import foo.hari.rideshare.rider.entity.RideStatus;

import java.util.UUID;

/** driverId is null until a driver is matched; cancelReason is set only for cancelled rides. */
public record RideStatusDTO(Long rideId, RideStatus status, UUID driverId, CancelReason cancelReason) { }
