package com.orion.starter.autoconfigure;

import com.orion.starter.properties.AuroraProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * Thread Pool Configuration
 * 
 * Provides thread pool configuration for async event processing
 * 
 * @author siman
 * @since 2023/6/1
 */
@Slf4j
@EnableAsync
public class ThreadPoolConfig {

    /**
     * Configure event processing thread pool
     */
    @Bean("eventTaskExecutor")
    @ConditionalOnMissingBean(name = "eventTaskExecutor")
    @ConditionalOnProperty(
        prefix = "aurora.event-bus",
        name = "async",
        havingValue = "true",
        matchIfMissing = true
    )
    public Executor eventTaskExecutor(AuroraProperties properties) {
        log.info("Configuring event task executor");
        
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        
        AuroraProperties.ThreadPool threadPoolConfig = properties.getThreadPool();
        
        executor.setCorePoolSize(threadPoolConfig.getCorePoolSize());
        executor.setMaxPoolSize(threadPoolConfig.getMaxPoolSize());
        executor.setQueueCapacity(threadPoolConfig.getQueueCapacity());
        executor.setKeepAliveSeconds(threadPoolConfig.getKeepAliveSeconds());
        executor.setThreadNamePrefix(threadPoolConfig.getThreadNamePrefix());
        executor.setWaitForTasksToCompleteOnShutdown(threadPoolConfig.isWaitForTasksToCompleteOnShutdown());
        executor.setAwaitTerminationSeconds(threadPoolConfig.getAwaitTerminationSeconds());
        
        // Set rejection policy
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        
        // Allow core threads to timeout
        executor.setAllowCoreThreadTimeOut(true);
        
        executor.initialize();
        
        log.info("Event task executor configured with core: {}, max: {}, queue: {}",
                threadPoolConfig.getCorePoolSize(),
                threadPoolConfig.getMaxPoolSize(),
                threadPoolConfig.getQueueCapacity());
        
        return executor;
    }

    /**
     * Configure event publishing thread pool
     */
    @Bean("eventPublishExecutor")
    @ConditionalOnMissingBean(name = "eventPublishExecutor")
    public Executor eventPublishExecutor(AuroraProperties properties) {
        log.info("Configuring event publish executor");
        
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        
        AuroraProperties.ThreadPool threadPoolConfig = properties.getThreadPool();
        
        // Event publishing uses smaller thread pool
        executor.setCorePoolSize(Math.max(2, threadPoolConfig.getCorePoolSize() / 2));
        executor.setMaxPoolSize(Math.max(5, threadPoolConfig.getMaxPoolSize() / 2));
        executor.setQueueCapacity(threadPoolConfig.getQueueCapacity() / 2);
        executor.setKeepAliveSeconds(threadPoolConfig.getKeepAliveSeconds());
        executor.setThreadNamePrefix("aurora-publish-");
        executor.setWaitForTasksToCompleteOnShutdown(threadPoolConfig.isWaitForTasksToCompleteOnShutdown());
        executor.setAwaitTerminationSeconds(threadPoolConfig.getAwaitTerminationSeconds());
        
        // Set rejection policy
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        
        executor.initialize();
        
        log.info("Event publish executor configured with core: {}, max: {}, queue: {}",
                executor.getCorePoolSize(),
                executor.getMaxPoolSize(),
                executor.getQueueCapacity());
        
        return executor;
    }

    /**
     * Configure event storage thread pool
     */
    @Bean("eventStoreExecutor")
    @ConditionalOnMissingBean(name = "eventStoreExecutor")
    public Executor eventStoreExecutor(AuroraProperties properties) {
        log.info("Configuring event store executor");
        
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        
        AuroraProperties.ThreadPool threadPoolConfig = properties.getThreadPool();
        
        // Event storage uses smaller thread pool
        executor.setCorePoolSize(Math.max(1, threadPoolConfig.getCorePoolSize() / 3));
        executor.setMaxPoolSize(Math.max(3, threadPoolConfig.getMaxPoolSize() / 3));
        executor.setQueueCapacity(threadPoolConfig.getQueueCapacity() / 3);
        executor.setKeepAliveSeconds(threadPoolConfig.getKeepAliveSeconds());
        executor.setThreadNamePrefix("aurora-store-");
        executor.setWaitForTasksToCompleteOnShutdown(threadPoolConfig.isWaitForTasksToCompleteOnShutdown());
        executor.setAwaitTerminationSeconds(threadPoolConfig.getAwaitTerminationSeconds());
        
        // Set rejection policy
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        
        executor.initialize();
        
        log.info("Event store executor configured with core: {}, max: {}, queue: {}",
                executor.getCorePoolSize(),
                executor.getMaxPoolSize(),
                executor.getQueueCapacity());
        
        return executor;
    }
}