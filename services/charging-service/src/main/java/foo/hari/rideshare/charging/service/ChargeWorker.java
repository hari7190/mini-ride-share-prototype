package foo.hari.rideshare.charging.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class ChargeWorker {

    private final ChargeService chargeService;

    @Scheduled(fixedDelayString = "${app.charging.poll-interval-ms}")
    public void processDueCharges() {
        try {
            while (chargeService.processNext()) {
                // keep going until nothing is due
            }
        } catch (DataAccessException e) {
            log.warn("Could not reach MongoDB, trying again later: {}", e.getMessage());
        }
    }
}
