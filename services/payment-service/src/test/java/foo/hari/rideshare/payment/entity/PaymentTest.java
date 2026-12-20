package foo.hari.rideshare.payment.entity;

import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Checks the shape of the MongoDB document, without a database. */
class PaymentTest {

    private final MappingMongoConverter converter = converter();

    @Test
    void isStoredWithReadableIdsAndExactAmounts() {
        Payment payment = payment();
        Document stored = new Document();
        converter.write(payment, stored);

        assertEquals("payment-1", stored.get("_id"));
        assertEquals(new Document("id", "rider-1").append("name", "alice"), stored.get("rider"));
        assertEquals(Decimal128.parse("11.87"), stored.get("total"));
        assertEquals(Decimal128.parse("1.37"),
                stored.get("breakdown", Document.class).getList("taxes", Document.class).get(0).get("amount"));
        assertEquals(payment, converter.read(Payment.class, stored));
    }

    private static MappingMongoConverter converter() {
        MongoCustomConversions conversions = new MongoCustomConversions(List.of());
        MongoMappingContext context = new MongoMappingContext();
        context.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingMongoConverter converter = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, context);
        converter.setCustomConversions(conversions);
        converter.afterPropertiesSet();
        return converter;
    }

    private static Payment payment() {
        return new Payment("payment-1", 42L, PaymentStatus.PENDING,
                new Payment.Person("rider-1", "alice"), new Payment.Person("driver-1", "bob"),
                new Payment.Location(-79.38, 43.65), new Payment.Location(-79.41, 43.69), new BigDecimal("5.000"),
                new Payment.Breakdown(new BigDecimal("3.00"), new BigDecimal("7.50"), new BigDecimal("10.50"),
                        List.of(new Payment.TaxAmount("HST", new BigDecimal("13"), new BigDecimal("1.37"))),
                        new BigDecimal("7.88"), new BigDecimal("2.62")),
                new BigDecimal("11.87"), "CAD",
                new Payment.Rates(new BigDecimal("1.50"), new BigDecimal("1.0"), new BigDecimal("75")),
                Instant.parse("2026-12-19T22:00:00Z"), Instant.parse("2026-12-19T22:00:01Z"),
                null, null, null);
    }
}
