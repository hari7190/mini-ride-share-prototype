package foo.hari.rideshare.rider.repository;

import foo.hari.rideshare.rider.entity.Ride;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface RideRepository extends JpaRepository<Ride, Long> {

    Optional<Ride> findByIdAndRiderId(Long id, UUID riderId);

    /** Locks the row: events for one ride arrive on several topics and can be handled concurrently. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Ride r where r.id = :id")
    Optional<Ride> findForUpdate(@Param("id") Long id);
}
