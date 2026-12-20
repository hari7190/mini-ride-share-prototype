package foo.hari.rideshare.payment.entity;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** What a rider owes for one ride, stored as one MongoDB document. */
@Document("payments")
public record Payment(
        @Id String id,
        @Indexed(unique = true) Long rideId,
        PaymentStatus status,
        Person rider,
        Person driver,
        Location pickup,
        Location destination,
        @Field(targetType = FieldType.DECIMAL128) BigDecimal distanceKm,
        Breakdown breakdown,
        @Field(targetType = FieldType.DECIMAL128) BigDecimal total,
        String currency,
        Rates rates,
        Instant completedAt,
        Instant createdAt,
        // Set once charging-service has an answer
        String gatewayReference,
        String failureReason,
        Instant settledAt
) {
    /** Without the explicit name, MongoDB would store the id as _id. */
    public record Person(@Field("id") String id, String name) {}

    public record Location(double longitude, double latitude) {}

    /** The subtotal is the fare before tax, which the driver and the platform share. */
    public record Breakdown(
            @Field(targetType = FieldType.DECIMAL128) BigDecimal flatFare,
            @Field(targetType = FieldType.DECIMAL128) BigDecimal distanceFare,
            @Field(targetType = FieldType.DECIMAL128) BigDecimal subtotal,
            List<TaxAmount> taxes,
            @Field(targetType = FieldType.DECIMAL128) BigDecimal driverShare,
            @Field(targetType = FieldType.DECIMAL128) BigDecimal platformShare) {}

    public record TaxAmount(
            String name,
            @Field(targetType = FieldType.DECIMAL128) BigDecimal ratePercent,
            @Field(targetType = FieldType.DECIMAL128) BigDecimal amount) {}

    /** The rates at the time, so that the amounts still make sense after a price change. */
    public record Rates(
            @Field(targetType = FieldType.DECIMAL128) BigDecimal ratePerKm,
            @Field(targetType = FieldType.DECIMAL128) BigDecimal distanceFactor,
            @Field(targetType = FieldType.DECIMAL128) BigDecimal driverSharePercent) {}
}
