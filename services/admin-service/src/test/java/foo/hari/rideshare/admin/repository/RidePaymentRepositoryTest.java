package foo.hari.rideshare.admin.repository;

import foo.hari.rideshare.admin.dto.AdminOverview.RideRow;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RidePaymentRepositoryTest {

    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final RidePaymentRepository repository = new RidePaymentRepository(mongo);

    @Test
    void paymentsAreAddedToTheirOwnRides() {
        when(mongo.find(any(Query.class), eq(Document.class), eq("payments"))).thenReturn(List.of(
                payment(1L, "6.50", "PAID", null),
                payment(3L, "11.09", "FAILED", "card_declined")));
        RideRow open = ride(4L, "ACCEPTED");
        RideRow withoutPayment = ride(2L, "COMPLETED");

        List<RideRow> rides = repository.addTo(
                List.of(open, ride(3L, "COMPLETED"), withoutPayment, ride(1L, "COMPLETED")));

        assertEquals(List.of(
                open,
                ride(3L, "COMPLETED").paidWith(new BigDecimal("11.09"), "CAD", "FAILED", "card_declined"),
                withoutPayment,
                ride(1L, "COMPLETED").paidWith(new BigDecimal("6.50"), "CAD", "PAID", null)), rides);
        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(query.capture(), eq(Document.class), eq("payments"));
        assertEquals(new Document("rideId", new Document("$in", List.of(3L, 2L, 1L))), query.getValue().getQueryObject());
    }

    @Test
    void nothingIsReadWithoutCompletedRides() {
        List<RideRow> rides = List.of(ride(1L, "PENDING"));
        assertEquals(rides, repository.addTo(rides));
        verifyNoInteractions(mongo);
    }

    @Test
    void ridesAreStillListedWhenMongoIsDown() {
        when(mongo.find(any(Query.class), eq(Document.class), eq("payments")))
                .thenThrow(new DataAccessResourceFailureException("down"));
        List<RideRow> rides = List.of(ride(1L, "COMPLETED"));
        assertEquals(rides, repository.addTo(rides));
    }

    private static RideRow ride(Long id, String status) {
        return new RideRow(id, status, null, "alice", "bob", -79.4, 43.6, -79.3, 43.7, null, null, null, null, null, null);
    }

    private static Document payment(Long rideId, String total, String status, String failureReason) {
        return new Document("rideId", rideId)
                .append("total", new Decimal128(new BigDecimal(total)))
                .append("currency", "CAD")
                .append("status", status)
                .append("failureReason", failureReason);
    }
}
