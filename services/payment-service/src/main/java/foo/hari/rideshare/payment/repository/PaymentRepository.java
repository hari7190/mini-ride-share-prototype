package foo.hari.rideshare.payment.repository;

import foo.hari.rideshare.payment.entity.Payment;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface PaymentRepository extends MongoRepository<Payment, String> {

    Optional<Payment> findByRideId(Long rideId);
}
