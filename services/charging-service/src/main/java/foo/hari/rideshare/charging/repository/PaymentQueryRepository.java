package foo.hari.rideshare.charging.repository;

import com.mongodb.client.MongoClient;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Optional;

/** Read-only access to the payments, which belong to payment-service. */
@Repository
public class PaymentQueryRepository {

    public record PendingPayment(String id, Long rideId, BigDecimal total, String currency) {}

    private final MongoTemplate payments;

    public PaymentQueryRepository(MongoClient client, @Value("${app.payments-database}") String database) {
        this.payments = new MongoTemplate(client, database);
    }

    /** Empty if the payment does not exist or is already settled. */
    public Optional<PendingPayment> findPending(String paymentId) {
        return Optional.ofNullable(payments.findById(paymentId, Document.class, "payments"))
            .filter(payment -> "PENDING".equals(payment.getString("status")))
            .map(payment -> new PendingPayment(
                paymentId,
                payment.getLong("rideId"),
                payment.get("total", Decimal128.class).bigDecimalValue(),
                payment.getString("currency")));
    }
}
