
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

        // 1. Tìm các yêu cầu PENDING quá hạn.
        List<Long> requestIds;

        try {
            requestIds =
                    requestRepository
                            .findExpiredPendingRequestIds(now);

        } catch (Exception ex) {
            log.error(
                    "Purchase request expiration scan failed",
                    ex
            );
            return;
        }

        int expired = 0;

        // 2. Xử lý mỗi yêu cầu trong
        // một transaction riêng.
        for (Long requestId : requestIds) {

            try {
                if (service.expireIfNeeded(requestId)) {
                    expired++;
                }

            } catch (Exception ex) {
                // Một yêu cầu lỗi không khiến
                // cả lượt quét phải dừng.
                log.error(
                        "Cannot expire purchase request {}",
                        requestId,
                        ex
                );
            }
        }

        // 3. Ghi log khi có thay đổi.
        if (expired > 0) {
            log.info(
                    "Purchase request expiration: "
                            + "{} requests expired",
                    expired
            );
        }
    }
}
