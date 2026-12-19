package foo.hari.rideshare.rider.activity;

public enum ActivityType {
    USER_REGISTERED,
    RIDE_REQUESTED,
    DRIVER_MATCHED,
    DRIVER_DECLINED,
    /** The matched driver was already on another ride or offline. */
    DRIVER_UNAVAILABLE,
    RIDE_ACCEPTED,
    RIDE_COMPLETED,
    RIDE_CANCELLED,
    RIDE_EXPIRED
}
