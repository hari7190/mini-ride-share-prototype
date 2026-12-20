package foo.hari.rideshare.admin.repository;

import foo.hari.rideshare.admin.dto.AdminOverview.DriverRow;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.IntStream;

/** Reads the live driver locations that location-tracker keeps in Redis. */
@Repository
@RequiredArgsConstructor
@Slf4j
public class DriverLocationRepository {

    static final String LOCATIONS = "driver:locations";
    /** Exists only while the driver keeps reporting. */
    static final String LAST_SEEN = "driver:last-seen:";

    private final StringRedisTemplate redis;

    /** Adds locations to the drivers who are still reporting one. */
    public List<DriverRow> addTo(List<DriverRow> drivers) {
        if (drivers.isEmpty()) {
            return drivers;
        }
        List<String> ids = drivers.stream().map(driver -> driver.id().toString()).toList();
        try {
            List<String> lastSeen = redis.opsForValue().multiGet(ids.stream().map(LAST_SEEN::concat).toList());
            List<Point> positions = redis.opsForGeo().position(LOCATIONS, ids.toArray(String[]::new));
            return IntStream.range(0, ids.size())
                    .mapToObj(i -> lastSeen.get(i) == null || positions.get(i) == null ? drivers.get(i)
                            : drivers.get(i).at(positions.get(i).getX(), positions.get(i).getY(), time(lastSeen.get(i))))
                    .toList();
        } catch (DataAccessException e) {
            log.warn("Could not read driver locations from Redis: {}", e.getMessage());
            return drivers; // the rest of the dashboard still works
        }
    }

    private static OffsetDateTime time(String epochMillis) {
        return Instant.ofEpochMilli(Long.parseLong(epochMillis)).atOffset(ZoneOffset.UTC);
    }
}
