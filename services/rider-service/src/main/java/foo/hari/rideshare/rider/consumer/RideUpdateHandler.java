package foo.hari.rideshare.rider.consumer;

import foo.hari.rideshare.rider.dto.RideExpiredEventDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import foo.hari.rideshare.rider.dto.DriverAssignedEventDTO;
import foo.hari.rideshare.rider.dto.RideAcceptedEventDTO;
import foo.hari.rideshare.rider.dto.RideCompletedEventDTO;
import foo.hari.rideshare.rider.dto.RideDeclinedEventDTO;
import foo.hari.rideshare.rider.service.RiderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Keeps the rider's view of a ride up to date from dispatch and driver events. */
@Component
@Slf4j
@RequiredArgsConstructor
public class RideUpdateHandler {

    private final ObjectMapper objectMapper;
    private final RiderService riderService;

    @KafkaListener(topics = "${app.kafka.topics.driver-assigned}")
    public void onDriverAssigned(String payload) {
        try {
            DriverAssignedEventDTO event = objectMapper.readValue(payload, DriverAssignedEventDTO.class);
            riderService.markMatched(event.tripId(), event.driverId());
        } catch (Exception e) {
            log.error("Failed to process driver assigned message payload={}", payload, e);
        }
    }

    @KafkaListener(topics = "${app.kafka.topics.ride-declined}")
    public void onRideDeclined(String payload) {
        try {
            RideDeclinedEventDTO event = objectMapper.readValue(payload, RideDeclinedEventDTO.class);
            riderService.markDeclined(event.tripId(), event.driverId());
        } catch (Exception e) {
            log.error("Failed to process ride declined message payload={}", payload, e);
        }
    }

    @KafkaListener(topics = "${app.kafka.topics.ride-accepted}")
    public void onRideAccepted(String payload) {
        try {
            RideAcceptedEventDTO event = objectMapper.readValue(payload, RideAcceptedEventDTO.class);
            riderService.markAccepted(event.tripId(), event.driverId());
        } catch (Exception e) {
            log.error("Failed to process ride accepted message payload={}", payload, e);
        }
    }

    @KafkaListener(topics = "${app.kafka.topics.ride-completed}")
    public void onRideCompleted(String payload) {
        try {
            RideCompletedEventDTO event = objectMapper.readValue(payload, RideCompletedEventDTO.class);
            riderService.markCompleted(event.tripId(), event.driverId());
        } catch (Exception e) {
            log.error("Failed to process ride completed message payload={}", payload, e);
        }
    }

    @KafkaListener(topics = "${app.kafka.topics.ride-expired}")
    public void onRideExpired(String payload) {
        try {
            riderService.markExpired(objectMapper.readValue(payload, RideExpiredEventDTO.class).tripId());
        } catch (Exception e) {
            log.error("Failed to process ride expired message payload={}", payload, e);
        }
    }
}
