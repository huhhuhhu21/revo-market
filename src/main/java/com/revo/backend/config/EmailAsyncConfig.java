package com.revo.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Thread pool riêng cho tác vụ gửi email thông báo thanh toán bất đồng bộ sau commit (best-effort).
 */
@Configuration
public class EmailAsyncConfig {

    private static final Logger log = LoggerFactory.getLogger(EmailAsyncConfig.class);

    @Bean(name = "emailTaskExecutor")
    public TaskExecutor emailTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("payment-email-");
        executor.setRejectedExecutionHandler((task, pool) ->
                log.warn("Payment email task rejected because emailTaskExecutor queue is full")
        );
        executor.initialize();
        return executor;
    }
}
