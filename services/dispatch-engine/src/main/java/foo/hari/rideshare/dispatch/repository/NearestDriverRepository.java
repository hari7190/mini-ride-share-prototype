package foo.hari.rideshare.dispatch.repository;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.geo.Distance;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoSearchCommandArgs;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.data.redis.domain.geo.Metrics;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * Finds drivers by combining their live locations in Redis (written by location-tracker) with
 * their status in Postgres (written by driver-service).
 */
@Repository
@Slf4j
public class NearestDriverRepository {

    /** Geo index with the last position of every driver, including those who stopped reporting. */
    static final String LOCATIONS = "driver:locations";
    /** Exists only while the driver keeps reporting. */
    static final String LAST_SEEN = "driver:last-seen:";

    private final StringRedisTemplate redis;
    private final JdbcClient jdbc;
    private final Distance maxDistance;

    public NearestDriverRepository(
            StringRedisTemplate redis,
            JdbcClient jdbc,
            @Value("${app.dispatch.max-pickup-distance-meters}") double maxDistanceMeters) {
        this.redis = redis;
        this.jdbc = jdbc;
        this.maxDistance = new Distance(maxDistanceMeters, Metrics.METERS);
    }

    /**
     * Picks the online driver closest to the pickup point, within the maximum pickup distance.
     *
     * @param longitude degrees (WGS-84)
     * @param latitude  degrees (WGS-84)
     * @param excludedDriverIds drivers to skip, such as those who already declined the ride
     */
    public Optional<String> findNearestDriverId(double longitude, double latitude, Collection<String> excludedDriverIds) {
        List<String> nearby;
        try {
            nearby = reportingDriversNear(longitude, latitude).stream()
                .filter(driverId -> !excludedDriverIds.contains(driverId))
                .toList();
        } catch (DataAccessException e) {
            // Same as finding nobody: the ride keeps waiting, and the retry job tries again
            log.warn("Could not read driver locations from Redis: {}", e.getMessage());
            return Optional.empty();
        }
        if (nearby.isEmpty()) {
            return Optional.empty();
        }
        Set<String> online = new HashSet<>(jdbc
            .sql("SELECT driver_id::text FROM drivers WHERE status = 'ONLINE' AND driver_id::text IN (:ids)")
            .param("ids", nearby)
            .query(String.class)
            .list());
        return nearby.stream().filter(online::contains).findFirst();
    }

    /** Nearest first. */
    private List<String> reportingDriversNear(double longitude, double latitude) {
        var results = redis.opsForGeo().search(
            LOCATIONS,
            GeoReference.fromCoordinate(longitude, latitude),
            maxDistance,
            GeoSearchCommandArgs.newGeoSearchArgs().sortAscending());
        if (results == null || results.getContent().isEmpty()) {
            return List.of();
        }
        List<String> driverIds = results.getContent().stream()
            .map(result -> result.getContent())
            .map(GeoLocation::getName)
            .toList();
        List<String> lastSeen = redis.opsForValue().multiGet(driverIds.stream().map(LAST_SEEN::concat).toList());
        return IntStream.range(0, driverIds.size())
            .filter(i -> lastSeen.get(i) != null)
            .mapToObj(driverIds::get)
            .toList();
    }
}
