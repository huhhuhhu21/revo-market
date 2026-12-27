package com.revo.backend.order.job;

import com.revo.backend.order.repository.ReturnRequestRepository;
import com.revo.backend.order.service.ReturnSellerResponseExpirationService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Job định kỳ quét các yêu cầu trả hàng quá hạn 24h phản hồi của người bán để chuyển lên ADMIN.
 */
@Component
public class ReturnSellerResponseExpirationJob {

    private static final Logger log =
            LoggerFactory.getLogger(ReturnSellerResponseExpirationJob.class);

    private final ReturnRequestRepository returnRepository;
    private final ReturnSellerResponseExpirationService service;

    public ReturnSellerResponseExpirationJob(
            ReturnRequestRepository returnRepository,
            ReturnSellerResponseExpirationService service
    ) {
        this.returnRepository = returnRepository;
        this.service = service;
    }

    @Scheduled(
            initialDelay = 18_000,
            fixedDelayString = "${app.jobs.fixed-delay-ms:60000}"
    )
    public void run() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        int escalated = 0;
        long afterId = 0L;
        final int maxBatches = 20;

        for (int batch = 0; batch < maxBatches; batch++) {
            List<Long> returnIds;
            try {
                returnIds = returnRepository.findExpiredSellerResponseIds(now, afterId);
            } catch (Exception ex) {
                log.error(
                        "Return seller response expiration scan failed (afterId={})",
                        afterId,
                        ex
                );
                return;
            }
            if (returnIds.isEmpty()) {
                break;
            }
            for (Long returnId : returnIds) {
                afterId = returnId;
                try {
                    if (service.escalateIfExpired(returnId)) {
                        escalated++;
                    }
                } catch (Exception ex) {
                    log.error(
                            "Cannot escalate expired seller response for return request {}",
                            returnId,
                            ex
                    );
                }
            }
            if (returnIds.size() < 100) {
                break;
            }
        }

        if (escalated > 0) {
            log.info(
                    "Return seller response expiration: {} requests escalated to admin",
                    escalated
            );
        }
    }
}
