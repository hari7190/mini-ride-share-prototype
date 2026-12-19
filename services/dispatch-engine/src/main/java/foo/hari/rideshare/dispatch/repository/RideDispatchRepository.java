package foo.hari.rideshare.dispatch.repository;

import foo.hari.rideshare.dispatch.entity.DispatchStatus;
import foo.hari.rideshare.dispatch.entity.RideDispatch;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RideDispatchRepository extends JpaRepository<RideDispatch, Long> {

    boolean existsByTripId(Long tripId);

    /** Locks the row: Kafka events and the retry job can work on the same ride at once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RideDispatch r where r.tripId = :tripId")
    Optional<RideDispatch> findForUpdate(@Param("tripId") Long tripId);

    /** Longest-waiting rides first. */
    @Query("select r.tripId from RideDispatch r where r.status = :status order by r.createdAt")
    List<Long> findTripIdsByStatus(@Param("status") DispatchStatus status, Limit limit);
}
