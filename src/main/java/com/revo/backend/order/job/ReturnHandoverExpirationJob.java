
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

        // 1. Tìm yêu cầu trả hàng quá hạn.
        List<Long> returnIds;

        try {
            returnIds =
                    returnRepository.findExpiredHandoverIds(
                            now
                    );

        } catch (Exception ex) {
            log.error(
                    "Return handover expiration scan failed",
                    ex
            );
            return;
        }

        int expired = 0;

        // 2. Mỗi yêu cầu xử lý trong transaction riêng.
        for (Long returnId : returnIds) {

            try {
                if (service.expireIfNeeded(returnId)) {
                    expired++;
                }

            } catch (Exception ex) {
                // Một yêu cầu lỗi không khiến toàn bộ
                // lượt quét phải dừng.
                log.error(
                        "Cannot expire return request {}",
                        returnId,
                        ex
                );
            }
        }

        if (expired > 0) {
            log.info(
                    "Return handover expiration: {} requests expired",
                    expired
            );
        }
    }
}
