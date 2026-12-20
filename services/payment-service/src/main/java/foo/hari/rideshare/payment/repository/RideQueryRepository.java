package foo.hari.rideshare.payment.repository;

import foo.hari.rideshare.payment.dto.CompletedRide;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/** Read-only queries against tables that belong to rider-service and auth-service. */
@Repository
@RequiredArgsConstructor
public class RideQueryRepository {

    private final JdbcClient jdbc;

    /** Empty if the ride does not exist or has no pickup or destination. */
    public Optional<CompletedRide> findRide(Long rideId, UUID driverId) {
        return jdbc.sql("""
                SELECT r.id AS ride_id,
                       r.rider_id::text AS rider_id, rider.username AS rider_name,
                       CAST(:driverId AS uuid)::text AS driver_id, driver.username AS driver_name,
                       ST_X(r.pickup_location) AS pickup_longitude, ST_Y(r.pickup_location) AS pickup_latitude,
                       ST_X(r.destination) AS destination_longitude, ST_Y(r.destination) AS destination_latitude,
                       ST_Distance(r.pickup_location::geography, r.destination::geography) / 1000 AS distance_km
                FROM rides r
                LEFT JOIN users rider ON rider.id = r.rider_id
                LEFT JOIN users driver ON driver.id = CAST(:driverId AS uuid)
                WHERE r.id = :rideId AND r.pickup_location IS NOT NULL AND r.destination IS NOT NULL
                """)
                .param("rideId", rideId)
                .param("driverId", driverId)
                .query(CompletedRide.class)
                .optional();
    }

    public boolean isAdmin(UUID userId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM users WHERE id = :id AND role = 'ADMIN')")
                .param("id", userId)
                .query(Boolean.class)
                .single();
    }
}
