package com.revo.backend.order.job;

import com.revo.backend.order.repository.OrderRepository;
import com.revo.backend.order.service.PaymentExpirationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Component
public class PaymentExpirationJob {
    private static final Logger log =
            LoggerFactory.getLogger(PaymentExpirationJob.class);

    private final OrderRepository orderRepository;
    private final PaymentExpirationService service;

    public PaymentExpirationJob(
            OrderRepository orderRepository,
            PaymentExpirationService service
    ) {
        this.orderRepository = orderRepository;
        this.service = service;
    }

    @Scheduled(
            initialDelay = 12_000,
            fixedDelayString = "${app.jobs.fixed-delay-ms:60000}"
    )
    public void run() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC)
                .truncatedTo(ChronoUnit.MILLIS);

        int canceled = 0;
        long afterId = 0L;
        final int maxBatches = 20;

        for (int batch = 0; batch < maxBatches; batch++) {
            List<Long> orderIds;
            try {
                orderIds = orderRepository.findExpiredPaymentOrderIds(now, afterId);
            } catch (Exception ex) {
                log.error("Payment expiration scan failed (afterId={})", afterId, ex);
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
                    log.error("Cannot auto cancel unpaid order {}", orderId, ex);
                }
            }
            if (orderIds.size() < 100) {
                break;
            }
        }

        if (canceled > 0) {
            log.info("Payment expiration: auto canceled {} orders", canceled);
        }
    }
}