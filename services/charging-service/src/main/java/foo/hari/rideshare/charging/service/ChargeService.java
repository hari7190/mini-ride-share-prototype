package foo.hari.rideshare.charging.service;

import foo.hari.rideshare.charging.entity.Charge;
import foo.hari.rideshare.charging.entity.ChargeStatus;
import foo.hari.rideshare.charging.gateway.GatewayResult;
import foo.hari.rideshare.charging.gateway.GatewayUnavailableException;
import foo.hari.rideshare.charging.gateway.PaymentGateway;
import foo.hari.rideshare.charging.repository.ChargeRepository;
import foo.hari.rideshare.charging.repository.PaymentQueryRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.KafkaException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

@Service
@Slf4j
public class ChargeService {

    /** Longer than an attempt can take, including the timeouts of the gateway and Kafka. */
    static final Duration LEASE = Duration.ofMinutes(1);

    private final PaymentQueryRepository payments;
    private final ChargeRepository charges;
    private final PaymentGateway gateway;
    private final ChargeResultPublisher publisher;
    private final Duration firstRetryDelay;
    private final Duration maxRetryDelay;

    public ChargeService(
            PaymentQueryRepository payments,
            ChargeRepository charges,
            PaymentGateway gateway,
            ChargeResultPublisher publisher,
            @Value("${app.charging.first-retry-delay}") Duration firstRetryDelay,
            @Value("${app.charging.max-retry-delay}") Duration maxRetryDelay) {
        this.payments = payments;
        this.charges = charges;
        this.gateway = gateway;
        this.publisher = publisher;
        this.firstRetryDelay = firstRetryDelay;
        this.maxRetryDelay = maxRetryDelay;
    }

    /** Only records the charge, so that a slow gateway never holds up the events behind this one. */
    public void handlePaymentPending(String paymentId) {
        var payment = payments.findPending(paymentId);
        if (payment.isEmpty()) {
            log.info("Skipping paymentId={}: it is already settled or no longer exists", paymentId);
            return;
        }
        Instant now = Instant.now();
        boolean created = charges.create(Charge.builder()
            .paymentId(paymentId)
            .rideId(payment.get().rideId())
            .amount(payment.get().total())
            .currency(payment.get().currency())
            .status(ChargeStatus.PENDING)
            .nextAttemptAt(now)
            .createdAt(now)
            .build());
        if (!created) {
            log.info("Ignoring repeated event for paymentId={}", paymentId);
        }
    }

    /**
     * Works on one open charge: asks the gateway if it has not answered yet, then publishes the
     * answer. Either step can fail, and is then repeated later.
     *
     * @return false if no charge is due
     */
    public boolean processNext() {
        Optional<Charge> due = charges.claimDue(Instant.now(), LEASE);
        due.ifPresent(this::process);
        return due.isPresent();
    }

    private void process(Charge charge) {
        try {
            if (charge.getStatus() == ChargeStatus.PENDING) {
                settle(charge, gateway.charge(charge.getPaymentId(), charge.getAmount(), charge.getCurrency()));
            }
            publisher.publish(charge);
            charge.setResultPublished(true);
            charges.save(charge);
        } catch (GatewayUnavailableException | KafkaException e) {
            // Never counts as a decline: the rider may have been charged already
            Duration delay = retryDelay(charge.getAttempts());
            charge.setNextAttemptAt(Instant.now().plus(delay));
            charges.save(charge);
            log.warn("Attempt {} failed for paymentId={}, trying again in {}s: {}",
                charge.getAttempts(), charge.getPaymentId(), delay.toSeconds(), e.getMessage());
        }
    }

    private void settle(Charge charge, GatewayResult result) {
        charge.setStatus(result.succeeded() ? ChargeStatus.SUCCEEDED : ChargeStatus.DECLINED);
        charge.setGatewayReference(result.reference());
        charge.setDeclineReason(result.reason());
        charge.setSettledAt(Instant.now());
        charges.save(charge);
        log.info("Charge {} for paymentId={} rideId={}: {} {} reference={}", charge.getStatus(),
            charge.getPaymentId(), charge.getRideId(), charge.getAmount(), charge.getCurrency(), result.reference());
    }

    /** Doubles with every attempt, up to the maximum. */
    Duration retryDelay(int attempts) {
        Duration delay = firstRetryDelay;
        for (int i = 1; i < attempts && delay.compareTo(maxRetryDelay) < 0; i++) {
            delay = delay.multipliedBy(2);
        }
        return delay.compareTo(maxRetryDelay) < 0 ? delay : maxRetryDelay;
    }
}
