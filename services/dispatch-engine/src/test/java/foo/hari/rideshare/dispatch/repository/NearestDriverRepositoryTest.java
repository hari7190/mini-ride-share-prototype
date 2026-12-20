package foo.hari.rideshare.dispatch.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoSearchCommandArgs;
import org.springframework.data.redis.core.GeoOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class NearestDriverRepositoryTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final GeoOperations<String, String> geo = mock(GeoOperations.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
    private final NearestDriverRepository repository = new NearestDriverRepository(redis, jdbc, 20000);

    @BeforeEach
    void setUp() {
        when(redis.opsForGeo()).thenReturn(geo);
        when(redis.opsForValue()).thenReturn(values);
    }

    @Test
    void picksTheNearestOnlineDriver() {
        nearby("near", "far");
        lastSeen("1", "1");
        online(List.of("near", "far"), "far", "near");
        assertEquals(Optional.of("near"), find());
    }

    @Test
    void skipsDriversWhoAreNotOnline() {
        nearby("near", "far");
        lastSeen("1", "1");
        online(List.of("near", "far"), "far");
        assertEquals(Optional.of("far"), find());
    }

    @Test
    void skipsDriversWhoStoppedReporting() {
        nearby("near", "far");
        lastSeen(null, "1");
        online(List.of("far"), "far");
        assertEquals(Optional.of("far"), find());
    }

    @Test
    void skipsExcludedDrivers() {
        nearby("near", "far");
        lastSeen("1", "1");
        online(List.of("far"), "far");
        assertEquals(Optional.of("far"), find("near"));
    }

    @Test
    void findsNobodyWithoutAskingPostgresWhenNoDriverIsNear() {
        nearby();
        assertEquals(Optional.empty(), find());
        verifyNoInteractions(jdbc);
    }

    @Test
    void findsNobodyWhenRedisIsDown() {
        when(geo.search(anyString(), any(GeoReference.class), any(Distance.class), any(GeoSearchCommandArgs.class)))
            .thenThrow(new RedisConnectionFailureException("down"));
        assertEquals(Optional.empty(), find());
    }

    private Optional<String> find(String... excluded) {
        return repository.findNearestDriverId(-79.38, 43.65, Set.of(excluded));
    }

    private void nearby(String... driverIds) {
        List<GeoResult<GeoLocation<String>>> results = Arrays.stream(driverIds)
            .map(id -> new GeoResult<>(new GeoLocation<>(id, null), new Distance(1)))
            .toList();
        when(geo.search(eq("driver:locations"), any(GeoReference.class), any(Distance.class), any(GeoSearchCommandArgs.class)))
            .thenReturn(new GeoResults<>(results));
    }

    private void lastSeen(String... times) {
        when(values.multiGet(List.of("driver:last-seen:near", "driver:last-seen:far"))).thenReturn(Arrays.asList(times));
    }

    private void online(List<String> asked, String... driverIds) {
        when(jdbc.sql(anyString()).param("ids", asked).query(String.class).list()).thenReturn(List.of(driverIds));
    }
}
