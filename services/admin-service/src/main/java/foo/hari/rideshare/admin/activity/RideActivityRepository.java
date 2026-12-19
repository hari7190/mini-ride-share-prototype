package foo.hari.rideshare.admin.activity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

public interface RideActivityRepository extends JpaRepository<RideActivity, Long> {

    boolean existsByTripIdAndType(Long tripId, String type);

    /** Does nothing if the record was already stored. */
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = """
            INSERT INTO ride_activity
                (topic, kafka_partition, kafka_offset, occurred_at, type, trip_id, rider_id, driver_id)
            VALUES (:topic, :partition, :offset, :occurredAt, :type,
                CAST(:tripId AS bigint), CAST(:riderId AS uuid), CAST(:driverId AS uuid))
            ON CONFLICT DO NOTHING
            """)
    void record(
            @Param("topic") String topic,
            @Param("partition") int partition,
            @Param("offset") long offset,
            @Param("occurredAt") Instant occurredAt,
            @Param("type") String type,
            @Param("tripId") Long tripId,
            @Param("riderId") UUID riderId,
            @Param("driverId") UUID driverId);
}
