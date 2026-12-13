
package com.revo.backend.purchase.job;

import com.revo.backend.purchase.repository.PurchaseRequestRepository;
import com.revo.backend.purchase.service.PurchaseRequestExpirationService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Component
public class PurchaseRequestExpirationJob {

    private static final Logger log =
            LoggerFactory.getLogger(
                    PurchaseRequestExpirationJob.class
            );

    private final PurchaseRequestRepository requestRepository;
    private final PurchaseRequestExpirationService service;

    public PurchaseRequestExpirationJob(
            PurchaseRequestRepository requestRepository,
            PurchaseRequestExpirationService service
    ) {
        this.requestRepository = requestRepository;
        this.service = service;
    }

    @Scheduled(
            initialDelay = 30_000,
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
            List<Long> requestIds;
            try {
                requestIds = requestRepository.findExpiredPendingRequestIds(now, afterId);
            } catch (Exception ex) {
                log.error("Purchase request expiration scan failed (afterId={})", afterId, ex);
                return;
            }
            if (requestIds.isEmpty()) {
                break;
            }
            for (Long requestId : requestIds) {
                afterId = requestId;
                try {
                    if (service.expireIfNeeded(requestId)) {
                        expired++;
                    }
                } catch (Exception ex) {
                    log.error("Cannot expire purchase request {}", requestId, ex);
                }
            }
            if (requestIds.size() < 100) {
                break;
            }
        }

        if (expired > 0) {
            log.info("Purchase request expiration: {} requests expired", expired);
        }
    }
}
