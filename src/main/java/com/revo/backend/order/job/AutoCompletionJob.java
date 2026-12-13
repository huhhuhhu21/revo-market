
package com.revo.backend.order.job;

import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.service.AutoCompletionService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Component
public class AutoCompletionJob {

    private static final Logger log =
            LoggerFactory.getLogger(
                    AutoCompletionJob.class
            );

    private final OrderRepository orderRepository;
    private final AutoCompletionService service;
    private final OrderTimeoutConfig timeoutConfig;

    public AutoCompletionJob(
            OrderRepository orderRepository,
            AutoCompletionService service,
            OrderTimeoutConfig timeoutConfig
    ) {
        this.orderRepository = orderRepository;
        this.service = service;
        this.timeoutConfig = timeoutConfig;
    }

    @Scheduled(
            initialDelay = 20_000,
            fixedDelayString = "${app.jobs.fixed-delay-ms:60000}"
    )
    public void run() {

        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        LocalDateTime cutoff = now.minusMinutes(timeoutConfig.getAutoCompleteMinutes());

        int completed = 0;
        long afterId = 0L;
        final int maxBatches = 20;

        // Trượt keyset cursor theo id để bản ghi lỗi (poison-pill) không làm tắc các lô phía sau.
        for (int batch = 0; batch < maxBatches; batch++) {
            List<Long> orderIds;
            try {
                orderIds = orderRepository.findAutoCompletableOrderIds(cutoff, afterId);
            } catch (Exception ex) {
                log.error("Auto completion scan failed (afterId={})", afterId, ex);
                return;
            }
            if (orderIds.isEmpty()) {
                break;
            }
            for (Long orderId : orderIds) {
                afterId = orderId;
                try {
                    if (service.completeIfEligible(orderId)) {
                        completed++;
                    }
                } catch (Exception ex) {
                    log.error("Cannot auto complete order {}", orderId, ex);
                }
            }
            if (orderIds.size() < 100) {
                break;
            }
        }

        if (completed > 0) {
            log.info("Auto completion: completed {} orders", completed);
        }
    }
}
