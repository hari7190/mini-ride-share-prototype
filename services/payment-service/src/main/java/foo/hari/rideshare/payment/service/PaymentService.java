package foo.hari.rideshare.payment.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.payment.config.PricingProperties;
import foo.hari.rideshare.payment.dto.CompletedRide;
import foo.hari.rideshare.payment.dto.PaymentPendingEvent;
import foo.hari.rideshare.payment.dto.PaymentSettledEvent;
import foo.hari.rideshare.payment.entity.Payment;
import foo.hari.rideshare.payment.entity.Payment.Breakdown;
import foo.hari.rideshare.payment.entity.Payment.Location;
import foo.hari.rideshare.payment.entity.Payment.Person;
import foo.hari.rideshare.payment.entity.Payment.Rates;
import foo.hari.rideshare.payment.entity.PaymentStatus;
import foo.hari.rideshare.payment.repository.PaymentRepository;
import foo.hari.rideshare.payment.repository.RideQueryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Works out what a ride costs. Charging it is up to whoever consumes the payment pending event. */
@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentService {

    private static final long SEND_TIMEOUT_SECONDS = 30;

    private final RideQueryRepository rides;
    private final PaymentRepository payments;
    private final FareCalculator fareCalculator;
    private final PricingProperties pricing;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.topics.payment-pending}")
    private String paymentPendingTopic;

    @Value("${app.kafka.events.payment-pending.type}")
    private String paymentPendingEventType;

    @Value("${app.kafka.events.payment-pending.version}")
    private String paymentPendingEventVersion;

    /**
     * Safe to repeat: the ride keeps its first payment, and only the event is sent again. The ride
     * event counts as handled once this returns, so a crash halfway never loses a payment.
     */
    public void handleRideCompleted(Long rideId, UUID driverId, Instant completedAt) {
        Optional<Payment> payment = payments.findByRideId(rideId);
        if (payment.isEmpty()) {
            payment = rides.findRide(rideId, driverId).map(ride -> payments.insert(createPayment(ride, completedAt)));
        }
        if (payment.isEmpty()) {
            log.error("No payment for rideId={}: the ride or its locations are missing", rideId);
            return;
        }
        if (payment.get().status() == PaymentStatus.PENDING) {
            publishPending(payment.get());
        }
    }

    /** Records how the charge ended. Repeated results change nothing. */
    public void settle(PaymentSettledEvent event, PaymentStatus status) {
        long changed = payments.settle(event.paymentId(), status, event.gatewayReference(), event.reason(), event.settledAt());
        if (changed == 0) {
            log.info("Ignoring {} for paymentId={}: it is already settled or no longer exists", status, event.paymentId());
        } else {
            log.info("paymentId={} is now {}", event.paymentId(), status);
        }
    }

    /** The payment for a ride, if this user is its rider or an admin. */
    public Optional<Payment> findForUser(Long rideId, UUID userId) {
        return payments.findByRideId(rideId)
            .filter(payment -> userId.toString().equals(payment.rider().id()) || rides.isAdmin(userId));
    }

    private Payment createPayment(CompletedRide ride, Instant completedAt) {
        BigDecimal distanceKm = BigDecimal.valueOf(ride.distanceKm()).setScale(3, RoundingMode.HALF_UP);
        Breakdown breakdown = fareCalculator.calculate(distanceKm);
        return new Payment(
            UUID.randomUUID().toString(),
            ride.rideId(),
            PaymentStatus.PENDING,
            new Person(ride.riderId(), ride.riderName()),
            new Person(ride.driverId(), ride.driverName()),
            new Location(ride.pickupLongitude(), ride.pickupLatitude()),
            new Location(ride.destinationLongitude(), ride.destinationLatitude()),
            distanceKm,
            breakdown,
            FareCalculator.total(breakdown),
            pricing.currency(),
            new Rates(pricing.ratePerKm(), pricing.distanceFactor(), pricing.driverSharePercent()),
            completedAt,
            Instant.now().truncatedTo(ChronoUnit.MILLIS), // as precise as MongoDB
            null, null, null);
    }

    private void publishPending(Payment payment) {
        PaymentPendingEvent event = new PaymentPendingEvent(
            payment.id(), payment.rideId(), payment.rider().id(), payment.driver().id(),
            payment.total(), payment.currency(), payment.createdAt());
        String payload;
        try {
            payload = objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize " + event, e);
        }
        Message<String> message = MessageBuilder.withPayload(payload)
            .setHeader(KafkaHeaders.TOPIC, paymentPendingTopic)
            .setHeader(KafkaHeaders.KEY, payment.rideId().toString())
            .setHeader("eventType", paymentPendingEventType)
            .setHeader("eventVersion", paymentPendingEventVersion)
            .build();
        try {
            kafkaTemplate.send(message).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException e) {
            throw new KafkaException("Could not publish payment pending for rideId=" + payment.rideId(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KafkaException("Interrupted while publishing payment pending for rideId=" + payment.rideId(), e);
        }
        log.info("Payment pending for rideId={}: {} {}", payment.rideId(), payment.total(), payment.currency());
    }
}
