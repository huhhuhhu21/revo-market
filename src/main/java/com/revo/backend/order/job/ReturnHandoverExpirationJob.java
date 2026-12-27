
package com.revo.backend.order.job;

import com.revo.backend.order.repository.ReturnRequestRepository;
import com.revo.backend.order.service.ReturnHandoverExpirationService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Component
public class ReturnHandoverExpirationJob {

    private static final Logger log =
            LoggerFactory.getLogger(
                    ReturnHandoverExpirationJob.class
            );

    private final ReturnRequestRepository returnRepository;
    private final ReturnHandoverExpirationService service;

    public ReturnHandoverExpirationJob(
            ReturnRequestRepository returnRepository,
            ReturnHandoverExpirationService service
    ) {
        this.returnRepository = returnRepository;
        this.service = service;
    }

    @Scheduled(
            initialDelay = 15_000,
            fixedDelayString = "${app.jobs.fixed-delay-ms:60000}"
    )
    public void run() {

        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        int expired = 0;
        long afterId = 0L;
        final int maxBatches = 20;

        for (int batch = 0; batch < maxBatches; batch++) {
            List<Long> returnIds;
            try {
                returnIds = returnRepository.findExpiredHandoverIds(now, afterId);
            } catch (Exception ex) {
                log.error("Return handover expiration scan failed (afterId={})", afterId, ex);
                return;
            }
            if (returnIds.isEmpty()) {
                break;
            }
            for (Long returnId : returnIds) {
                afterId = returnId;
                try {
                    if (service.expireIfNeeded(returnId)) {
                        expired++;
                    }
                } catch (Exception ex) {
                    log.error("Cannot expire return request {}", returnId, ex);
                }
            }
            if (returnIds.size() < 100) {
                break;
            }
        }

        if (expired > 0) {
            log.info("Return handover expiration: {} requests expired", expired);
        }
    }
}
