package foo.hari.rideshare.payment.entity;

public enum PaymentStatus {
    /** Calculated, but not charged yet. */
    PENDING,
    PAID,
    /** The payment gateway declined the charge. */
    FAILED
}
