package foo.hari.rideshare.charging.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.util.Map;

@Configuration
@Slf4j
public class KafkaConfig {

    /**
     * Keeps retrying while a database or Kafka is unavailable, as skipping the event would lose
     * the payment. Any other error would only repeat, so that event is logged and skipped.
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler() {
        DefaultErrorHandler handler = new DefaultErrorHandler(new FixedBackOff(5000, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.setClassifications(Map.of(DataAccessException.class, true, KafkaException.class, true), false);
        handler.setRetryListeners((message, error, attempt) -> log.warn(
            "Attempt {} failed for topic={} partition={} offset={}",
            attempt, message.topic(), message.partition(), message.offset(), error));
        return handler;
    }
}
