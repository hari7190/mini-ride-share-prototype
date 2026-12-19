package foo.hari.rideshare.rider.repository;

import foo.hari.rideshare.rider.dto.AdminOverview.ActivityRow;
import foo.hari.rideshare.rider.dto.AdminOverview.Counts;
import foo.hari.rideshare.rider.dto.AdminOverview.DriverRow;
import foo.hari.rideshare.rider.dto.AdminOverview.RideRow;
import foo.hari.rideshare.rider.dto.AdminOverview.RiderRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Read-only queries for the admin dashboard. They also read {@code users}, {@code drivers} and
 * {@code driver_locations}, which belong to the other services but share this database.
 */
@Repository
@RequiredArgsConstructor
public class AdminQueryRepository {

    private static final String ACTIVITY = """
            SELECT a.id, a.occurred_at, a.type, a.trip_id AS ride_id,
                   ru.username AS rider, du.username AS driver
            FROM ride_activity a
            LEFT JOIN rides r ON r.id = a.trip_id
            LEFT JOIN users ru ON ru.id = COALESCE(a.rider_id, r.rider_id)
            LEFT JOIN users du ON du.id = a.driver_id
            """;

    private final JdbcClient jdbc;

    public boolean isAdmin(UUID userId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM users WHERE id = :id AND role = 'ADMIN')")
                .param("id", userId)
                .query(Boolean.class)
                .single();
    }

    public Counts counts() {
        return jdbc.sql("""
                SELECT d.*, u.*, r.*
                FROM (SELECT count(*) FILTER (WHERE status = 'ONLINE') AS drivers_online,
                             count(*) FILTER (WHERE status = 'BUSY') AS drivers_busy,
                             count(*) FILTER (WHERE status = 'OFFLINE') AS drivers_offline
                      FROM drivers) d,
                     (SELECT count(*) AS riders FROM users WHERE role = 'RIDER') u,
                     (SELECT count(*) FILTER (WHERE status = 'PENDING') AS rides_waiting,
                             count(*) FILTER (WHERE status IN ('MATCHED', 'ACCEPTED')) AS rides_active,
                             count(*) FILTER (WHERE status = 'COMPLETED') AS rides_completed,
                             count(*) FILTER (WHERE status = 'CANCELLED') AS rides_cancelled
                      FROM rides) r
                """).query(Counts.class).single();
    }

    /** Drivers on a ride first, then online ones. */
    public List<DriverRow> drivers(int limit) {
        return jdbc.sql("""
                SELECT d.driver_id AS id, d.name, d.status,
                       d.current_trip_id::bigint AS ride_id, d.current_trip_status AS ride_status,
                       ST_X(l.current_location) AS longitude, ST_Y(l.current_location) AS latitude,
                       l.updated_at AS last_seen_at,
                       (SELECT count(*) FROM rides r
                        WHERE r.driver_id = d.driver_id AND r.status = 'COMPLETED') AS completed_rides
                FROM drivers d
                LEFT JOIN driver_locations l ON l.driver_id = d.driver_id
                ORDER BY CASE d.status WHEN 'BUSY' THEN 0 WHEN 'ONLINE' THEN 1 ELSE 2 END, d.name
                LIMIT :limit
                """).param("limit", limit).query(DriverRow.class).list();
    }

    /** Riders with the most recent rides first. */
    public List<RiderRow> riders(int limit) {
        return jdbc.sql("""
                SELECT u.id, u.username AS name, open_ride.id AS ride_id, open_ride.status AS ride_status,
                       totals.total_rides, totals.completed_rides, totals.cancelled_rides
                FROM users u
                CROSS JOIN LATERAL (
                    SELECT count(*) AS total_rides,
                           count(*) FILTER (WHERE r.status = 'COMPLETED') AS completed_rides,
                           count(*) FILTER (WHERE r.status = 'CANCELLED') AS cancelled_rides,
                           max(r.id) AS last_ride_id
                    FROM rides r WHERE r.rider_id = u.id) totals
                LEFT JOIN LATERAL (
                    SELECT r.id, r.status FROM rides r
                    WHERE r.rider_id = u.id AND r.status NOT IN ('COMPLETED', 'CANCELLED')
                    ORDER BY r.id DESC LIMIT 1) open_ride ON true
                WHERE u.role = 'RIDER'
                ORDER BY totals.last_ride_id DESC NULLS LAST, u.username
                LIMIT :limit
                """).param("limit", limit).query(RiderRow.class).list();
    }

    /** Newest first. Times come from the activity log, so they are null for rides from before it existed. */
    public List<RideRow> rides(int limit) {
        return jdbc.sql("""
                SELECT r.id, r.status, r.cancel_reason, ru.username AS rider, du.username AS driver,
                       ST_X(r.pickup_location) AS pickup_longitude, ST_Y(r.pickup_location) AS pickup_latitude,
                       ST_X(r.destination) AS destination_longitude, ST_Y(r.destination) AS destination_latitude,
                       times.requested_at, times.updated_at
                FROM rides r
                LEFT JOIN users ru ON ru.id = r.rider_id
                LEFT JOIN users du ON du.id = r.driver_id
                CROSS JOIN LATERAL (
                    SELECT min(a.occurred_at) FILTER (WHERE a.type = 'RIDE_REQUESTED') AS requested_at,
                           max(a.occurred_at) AS updated_at
                    FROM ride_activity a WHERE a.trip_id = r.id) times
                ORDER BY r.id DESC
                LIMIT :limit
                """).param("limit", limit).query(RideRow.class).list();
    }

    /** Newest first, leaving out events about users and rides that have since been deleted. */
    public List<ActivityRow> activity(int limit) {
        return jdbc.sql(ACTIVITY + """
                WHERE r.id IS NOT NULL OR (a.trip_id IS NULL AND COALESCE(ru.id, du.id) IS NOT NULL)
                ORDER BY a.occurred_at DESC, a.id DESC
                LIMIT :limit
                """).param("limit", limit).query(ActivityRow.class).list();
    }

    public List<ActivityRow> rideActivity(Long rideId) {
        return jdbc.sql(ACTIVITY + """
                WHERE r.id = :rideId
                ORDER BY a.occurred_at DESC, a.id DESC
                """).param("rideId", rideId).query(ActivityRow.class).list();
    }
}
