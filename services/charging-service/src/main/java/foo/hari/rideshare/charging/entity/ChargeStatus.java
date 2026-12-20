package foo.hari.rideshare.charging.entity;

public enum ChargeStatus {
    /** No answer from the gateway yet, so the rider may or may not have been charged. */
    PENDING,
    SUCCEEDED,
    DECLINED
}
