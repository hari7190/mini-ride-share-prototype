package foo.hari.rideshare.dispatch.service;

import foo.hari.rideshare.dispatch.entity.DispatchStatus;
import foo.hari.rideshare.dispatch.repository.RideDispatchRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Keeps looking for a driver for rides that had none nearby when they were requested. */
@Component
@RequiredArgsConstructor
@Slf4j
public class DispatchRetryJob {

    private static final Limit BATCH = Limit.of(100);

    private final RideDispatchRepository rideDispatchRepository;
    private final DispatchService dispatchService;

    @Scheduled(fixedDelayString = "${app.dispatch.retry-interval-ms}")
    public void retryWaitingRides() {
        for (Long tripId : rideDispatchRepository.findTripIdsByStatus(DispatchStatus.SEARCHING, BATCH)) {
            try {
                dispatchService.retrySearch(tripId);
            } catch (Exception e) {
                log.error("Retry failed for tripId={}", tripId, e);
            }
        }
    }
}
