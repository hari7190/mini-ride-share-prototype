package foo.hari.rideshare.admin.activity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * One Kafka event, kept for the admin activity feed.
 *
 * <p>Kafka can deliver a record twice, so its position identifies it. The timestamp is part of
 * that identity because offsets start again at 0 if the broker loses its data.
 */
@Entity
@Table(name = "ride_activity",
        uniqueConstraints = @UniqueConstraint(
                name = "ride_activity_record_key",
                columnNames = {"topic", "kafka_partition", "kafka_offset", "occurred_at"}),
        indexes = {
                @Index(name = "ride_activity_trip_idx", columnList = "trip_id"),
                @Index(name = "ride_activity_time_idx", columnList = "occurred_at")
        })
@Getter
@NoArgsConstructor
public class RideActivity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String topic;

    @Column(name = "kafka_partition", nullable = false)
    private int kafkaPartition;

    @Column(name = "kafka_offset", nullable = false)
    private long kafkaOffset;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    /** An {@link ActivityType} name; a plain string so new types need no schema change. */
    @Column(nullable = false)
    private String type;

    /** Null for events about a user rather than a ride. */
    @Column(name = "trip_id")
    private Long tripId;

    @Column(name = "rider_id")
    private UUID riderId;

    @Column(name = "driver_id")
    private UUID driverId;
}
