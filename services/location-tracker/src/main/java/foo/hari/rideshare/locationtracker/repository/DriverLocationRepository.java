package foo.hari.rideshare.locationtracker.repository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.time.Instant;

/**
 * Live driver locations in Redis, which dispatch-engine and admin-service read.
 *
 * <ul>
 *   <li>{@code driver:locations}: geo index holding the last position of every driver.</li>
 *   <li>{@code driver:last-seen:<driver id>}: when that was, in epoch milliseconds. It expires when the
 *       driver stops reporting. Redis cannot expire single members of the index, so a position
 *       only counts while this key exists.</li>
 * </ul>
 */
@Repository
public class DriverLocationRepository {

    static final String LOCATIONS = "driver:locations";
    static final String LAST_SEEN = "driver:last-seen:";

    private final StringRedisTemplate redis;
    private final Duration timeout;

    public DriverLocationRepository(
            StringRedisTemplate redis,
            @Value("${app.location.driver-timeout-seconds}") long timeoutSeconds) {
        this.redis = redis;
        this.timeout = Duration.ofSeconds(timeoutSeconds);
    }

    public void save(String driverId, double longitude, double latitude, Instant seenAt) {
        // One transaction, so that a fresh last-seen time never vouches for an old position
        redis.execute(new SessionCallback<Object>() {
            @Override
            @SuppressWarnings("unchecked")
            public <K, V> Object execute(RedisOperations<K, V> operations) throws DataAccessException {
                RedisOperations<String, String> ops = (RedisOperations<String, String>) operations;
                ops.multi();
                ops.opsForGeo().add(LOCATIONS, new Point(longitude, latitude), driverId);
                ops.opsForValue().set(LAST_SEEN + driverId, Long.toString(seenAt.toEpochMilli()), timeout);
                return ops.exec();
            }
        });
    }
}
