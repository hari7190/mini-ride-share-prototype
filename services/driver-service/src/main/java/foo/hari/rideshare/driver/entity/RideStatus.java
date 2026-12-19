package foo.hari.rideshare.driver.entity;

public enum RideStatus {
    MATCHED,
    ACCEPTED,
    DECLINED,
    FINISHED,
    /** Event only: the driver was already on another ride when this one was assigned. */
    DRIVER_BUSY
}
