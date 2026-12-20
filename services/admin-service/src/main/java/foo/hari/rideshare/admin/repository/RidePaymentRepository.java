package foo.hari.rideshare.admin.repository;

import foo.hari.rideshare.admin.dto.AdminOverview.RideRow;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.springframework.dao.DataAccessException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.springframework.data.mongodb.core.query.Criteria.where;

/** Reads the payments, which belong to payment-service. */
@Repository
@RequiredArgsConstructor
@Slf4j
public class RidePaymentRepository {

    private final MongoTemplate mongo;

    /** Adds the payment to the rides that have one. Only completed rides do. */
    public List<RideRow> addTo(List<RideRow> rides) {
        List<Long> completed = rides.stream()
                .filter(ride -> "COMPLETED".equals(ride.status()))
                .map(RideRow::id)
                .toList();
        if (completed.isEmpty()) {
            return rides;
        }
        Query query = Query.query(where("rideId").in(completed));
        query.fields().include("rideId", "total", "currency", "status", "failureReason");
        try {
            Map<Long, Document> payments = mongo.find(query, Document.class, "payments").stream()
                    .collect(Collectors.toMap(payment -> payment.getLong("rideId"), Function.identity()));
            return rides.stream()
                    .map(ride -> payments.containsKey(ride.id()) ? withPayment(ride, payments.get(ride.id())) : ride)
                    .toList();
        } catch (DataAccessException e) {
            log.warn("Could not read payments from MongoDB: {}", e.getMessage());
            return rides; // the rest of the dashboard still works
        }
    }

    private static RideRow withPayment(RideRow ride, Document payment) {
        return ride.paidWith(
                payment.get("total", Decimal128.class).bigDecimalValue(),
                payment.getString("currency"),
                payment.getString("status"),
                payment.getString("failureReason"));
    }
}
