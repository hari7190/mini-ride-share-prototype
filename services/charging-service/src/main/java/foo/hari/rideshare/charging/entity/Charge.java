package foo.hari.rideshare.charging.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

import java.math.BigDecimal;
import java.time.Instant;

/** Our side of one charge at the payment gateway. It is open until its result is published. */
@Document("charges")
@CompoundIndex(name = "open_charges", def = "{'resultPublished': 1, 'nextAttemptAt': 1}")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Charge {

    /** Also the idempotency key at the gateway, so a payment can never be charged twice. */
    @Id
    private String paymentId;

    private Long rideId;

    @Field(targetType = FieldType.DECIMAL128)
    private BigDecimal amount;

    private String currency;

    private ChargeStatus status;

    private int attempts;

    private Instant nextAttemptAt;

    private String gatewayReference;

    private String declineReason;

    /** When the gateway's answer arrived. */
    private Instant settledAt;

    private boolean resultPublished;

    private Instant createdAt;
}
