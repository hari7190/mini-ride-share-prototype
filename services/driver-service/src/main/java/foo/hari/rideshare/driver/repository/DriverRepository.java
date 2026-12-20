package foo.hari.rideshare.driver.repository;

import foo.hari.rideshare.driver.entity.Driver;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigInteger;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DriverRepository extends JpaRepository<Driver, UUID> {

    /** Locks the row so concurrent requests and Kafka events for one driver apply one at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Driver d where d.driverId = :driverId")
    Optional<Driver> findForUpdate(@Param("driverId") UUID driverId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Driver d where d.currentTripId = :tripId")
    Optional<Driver> findByTripForUpdate(@Param("tripId") BigInteger tripId);

    /**
     * Status of a ride in rider-service's table. The lock makes a cancellation wait until the
     * caller's transaction ends, so a ride cannot be cancelled while it is being assigned.
     */
    @Query(nativeQuery = true, value = "SELECT status FROM rides WHERE id = :tripId FOR SHARE")
    Optional<String> findRideStatusForShare(@Param("tripId") Long tripId);
}
