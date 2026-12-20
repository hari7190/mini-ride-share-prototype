package foo.hari.rideshare.payment.repository;

import foo.hari.rideshare.payment.entity.Payment;
import foo.hari.rideshare.payment.entity.PaymentStatus;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.data.mongodb.repository.Update;

import java.time.Instant;
import java.util.Optional;

public interface PaymentRepository extends MongoRepository<Payment, String> {

    Optional<Payment> findByRideId(Long rideId);

    /** Only changes a pending payment, so the first result stands. Returns how many changed. */
    @Query("{ '_id': ?0, 'status': 'PENDING' }")
    @Update("{ '$set': { 'status': ?1, 'gatewayReference': ?2, 'failureReason': ?3, 'settledAt': ?4 } }")
    long settle(String id, PaymentStatus status, String gatewayReference, String failureReason, Instant settledAt);
}
