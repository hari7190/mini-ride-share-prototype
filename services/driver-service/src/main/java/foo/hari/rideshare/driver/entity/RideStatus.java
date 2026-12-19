package foo.hari.rideshare.driver.entity;

public enum RideStatus {
    MATCHED,
    ACCEPTED,
    DECLINED,
    FINISHED,
    /** Event only: the driver was on another ride or offline when this one was assigned. */
    DRIVER_BUSY
}
