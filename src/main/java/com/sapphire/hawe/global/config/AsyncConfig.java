package com.sapphire.hawe.global.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration
@EnableAsync
public class AsyncConfig {
    private static final Logger log = LoggerFactory.getLogger(AsyncConfig.class);

    // Keep unqualified @Scheduled tasks on the original single-thread default scheduler.
    @Bean("taskScheduler")
    public ThreadPoolTaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("scheduling-");
        return scheduler;
    }

    @Bean("badgeMintScheduler")
    public ThreadPoolTaskScheduler badgeMintScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler() {
            @Override
            public void shutdown() {
                // Spring 7 may pause a cached context with a thread in beforeExecute.
                // Reject future ticks first, then release that thread so graceful shutdown can finish.
                initiateShutdown();
                start();
                super.shutdown();
            }
        };
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("badge-mint-");
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        // Finish active work, but do not retain a future polling tick during shutdown.
        scheduler.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        scheduler.setAwaitTerminationSeconds(10);
        scheduler.setErrorHandler(error -> log.warn("Badge mint scheduler error: {}", error.getClass().getSimpleName()));
        return scheduler;
    }

    @Bean("visionExecutor")
    public ThreadPoolTaskExecutor visionExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("vision-");
        executor.setRejectedExecutionHandler((task, pool) -> log.warn("Vision queue full; review discarded"));
        return executor;
    }

    @Bean("insightExecutor")
    public ThreadPoolTaskExecutor insightExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("insight-");
        // A discarded job remains GENERATING and can be restarted after five minutes.
        executor.setRejectedExecutionHandler((task, pool) -> log.warn("Insight queue full; generation discarded"));
        return executor;
    }

    @Bean("badgeExecutor")
    public ThreadPoolTaskExecutor badgeExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("badge-");
        executor.setRejectedExecutionHandler((task, pool) -> log.warn("Badge queue full; evaluation discarded"));
        return executor;
    }
}
