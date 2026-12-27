
package com.revo.backend.order.job;

import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.service.CodSettlementService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Component
public class CodSettlementJob {

    private static final Logger log =
            LoggerFactory.getLogger(CodSettlementJob.class);

    private final OrderRepository orderRepository;
    private final CodSettlementService service;
    private final OrderTimeoutConfig timeoutConfig;

    public CodSettlementJob(
            OrderRepository orderRepository,
            CodSettlementService service,
            OrderTimeoutConfig timeoutConfig
    ) {
        this.orderRepository = orderRepository;
        this.service = service;
        this.timeoutConfig = timeoutConfig;
    }

    @Scheduled(
            initialDelay = 25_000,
            fixedDelayString = "${app.jobs.fixed-delay-ms:60000}"
    )
    public void run() {

        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        LocalDateTime cutoff = now.minusMinutes(timeoutConfig.getCodSettleMinutes());

        int settled = 0;
        long afterId = 0L;
        final int maxBatches = 20;

        for (int batch = 0; batch < maxBatches; batch++) {
            List<Long> orderIds;
            try {
                orderIds = orderRepository.findCodSettlementCandidates(cutoff, afterId);
            } catch (Exception ex) {
                log.error("COD settlement scan failed (afterId={})", afterId, ex);
                return;
            }
            if (orderIds.isEmpty()) {
                break;
            }
            for (Long orderId : orderIds) {
                afterId = orderId;
                try {
                    if (service.settleIfEligible(orderId)) {
                        settled++;
                    }
                } catch (Exception ex) {
                    log.error("Cannot settle COD for order {}", orderId, ex);
                }
            }
            if (orderIds.size() < 100) {
                break;
            }
        }

        if (settled > 0) {
            log.info("COD settlement: settled {} orders", settled);
        }
    }
}
