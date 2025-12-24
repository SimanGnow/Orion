package com.orion.starter.autoconfigure;

import com.orion.infrastructure.event.compensation.CompensationScheduler;
import com.orion.infrastructure.event.domain.EventHandlerInvoker;
import com.orion.infrastructure.extension.BaseRepositoryFactoryBean;
import com.orion.starter.properties.EventScheduleProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Aurora DDD Domain Event AutoConfiguration
 * 
 * Provides automatic configuration for:
 * - Domain event bus
 * - Event store with outbox pattern
 * - Event processing and handling
 * - Thread pool management
 * - Event serialization
 * 
 * @author siman
 * @since 2023/6/1
 */
@Slf4j
@AutoConfiguration
@ConditionalOnProperty(prefix = "aurora", name = "enabled", havingValue = "true", matchIfMissing = true)
@EntityScan(basePackages = {
    "com.orion.infrastructure",
    "com.orion.domain"
})
@Import({
    EventBusConfig.class,
    EventStoreConfig.class,
    ThreadPoolConfig.class,
    EventHandlerConfig.class
})
public class DomainEventAutoConfig {

    /**
     * 领域仓储使用自定义工厂，注入 DomainEventCollector 以支持聚合根事件采集
     */
    @Configuration
    @EnableJpaRepositories(
        basePackages = "com.orion.domain",
        repositoryFactoryBeanClass = BaseRepositoryFactoryBean.class
    )
    static class DomainJpaRepositoriesConfig {
    }

    /**
     * 基础设施仓储（含 Outbox 等）使用默认工厂，避免与事件采集器形成循环依赖
     */
    @Configuration
    @EnableJpaRepositories(
        basePackages = "com.orion.infrastructure.persistence.jpa.repository"
    )
    static class InfrastructureJpaRepositoriesConfig {
    }

    /**
     * 配置事件处理组件
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "aurora.event-bus", name = "enabled", havingValue = "true", matchIfMissing = true)
    public EventHandlerInvoker eventHandlingComponent() {
        log.info("Configuring event handling component");
        return new EventHandlerInvoker();
    }


    /**
     * 配置事件补偿任务
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "aurora.event-schedule", name = "enabled", havingValue = "true", matchIfMissing = true)
    public CompensationScheduler compensationScheduler(EventScheduleProperties eventScheduleProperties) {
        return new CompensationScheduler(eventScheduleProperties.getCompensateLimit());
    }
}
