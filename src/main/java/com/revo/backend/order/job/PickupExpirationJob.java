
package com.revo.backend.order.job;

import com.revo.backend.config.OrderTimeoutConfig;
import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.service.PickupExpirationService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Component
public class PickupExpirationJob {

    private static final Logger log =
            LoggerFactory.getLogger(
                    PickupExpirationJob.class
            );

    private final OrderRepository orderRepository;
    private final PickupExpirationService service;
    private final OrderTimeoutConfig timeoutConfig;

    public PickupExpirationJob(
            OrderRepository orderRepository,
            PickupExpirationService service,
            OrderTimeoutConfig timeoutConfig
    ) {
        this.orderRepository = orderRepository;
        this.service = service;
        this.timeoutConfig = timeoutConfig;
    }

    // Chạy lần đầu sau 10 giây kể từ khi
    // scheduler khởi động.
    // Sau mỗi lượt hoàn thành, nghỉ 60 giây.
    @Scheduled(
            initialDelay = 10_000,
            fixedDelayString = "${app.jobs.fixed-delay-ms:60000}"
    )
    public void run() {

        LocalDateTime now =
                LocalDateTime.now(ZoneOffset.UTC)
                        .truncatedTo(ChronoUnit.MILLIS);

        LocalDateTime cutoff = now.minusMinutes(timeoutConfig.getPickupDeadlineMinutes());

        int canceled = 0;
        long afterId = 0L;
        final int maxBatches = 20;

        for (int batch = 0; batch < maxBatches; batch++) {
            List<Long> orderIds;
            try {
                orderIds = orderRepository.findExpiredPickupOrderIds(cutoff, afterId);
            } catch (Exception ex) {
                log.error("Pickup expiration scan failed (afterId={})", afterId, ex);
                return;
            }
            if (orderIds.isEmpty()) {
                break;
            }
            for (Long orderId : orderIds) {
                afterId = orderId;
                try {
                    if (service.cancelIfExpired(orderId)) {
                        canceled++;
                    }
                } catch (Exception ex) {
                    log.error("Cannot auto cancel order {}", orderId, ex);
                }
            }
            if (orderIds.size() < 100) {
                break;
            }
        }

        if (canceled > 0) {
            log.info("Pickup expiration: auto canceled {} orders", canceled);
        }
    }
}
