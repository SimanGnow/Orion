package com.orion.starter.autoconfigure;

import com.orion.core.event.EventProcessingMode;
import com.orion.core.event.EventProcessingStrategy;
import com.orion.core.event.bus.DomainEventBus;
import com.orion.core.event.bus.EventBus;
import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.infrastructure.event.bus.*;
import com.orion.infrastructure.event.domain.EventHandlerInvoker;
import com.orion.infrastructure.event.process.AsyncEventProcessingStrategy;
import com.orion.infrastructure.event.process.DirectEventProcessingStrategy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.util.EnumMap;

/**
 * Event Bus Configuration
 * 
 * Supports multiple event bus implementations:
 * - In-memory event bus (default)
 * - Kafka event bus (future)
 * - RabbitMQ event bus (future)
 * 
 * @author siman
 * @since 2023/6/1
 */
@Slf4j
@EnableConfigurationProperties(AsyncEventBusProperties.class)
public class EventBusConfig {

    /**
     * Configure in-memory event bus (always exists)
     */
    @Bean
    @Primary
    @ConditionalOnMissingBean(EventBus.class)
    public DomainEventBus domainEventBus(EventHandlerInvoker eventHandlerInvoker,
                                         AsyncEventProcessingStrategy asyncStrategy) {
        EnumMap<EventProcessingMode, EventProcessingStrategy> strategies =
                new EnumMap<>(EventProcessingMode.class);
        strategies.put(EventProcessingMode.SYNC, DirectEventProcessingStrategy.INSTANCE);
        strategies.put(EventProcessingMode.ASYNC, asyncStrategy);
        strategies.put(EventProcessingMode.AUTO, DirectEventProcessingStrategy.INSTANCE);

        return new InMemoryEventBus(eventHandlerInvoker, strategies);
    }

    @Bean
    @ConditionalOnMissingBean
    public AsyncEventProcessingStrategy asyncEventProcessingStrategy(AsyncEventBusProperties asyncEventBusProperties) {
        return new AsyncEventProcessingStrategy(asyncEventBusProperties);
    }

//    /**
//     * Configure Redis distributed event bus
//     *
//     * 只有当 aurora.event-bus.type=redis 时才创建
//     */
//    @Bean
//    @ConditionalOnClass(StringRedisTemplate.class)
//    @ConditionalOnProperty(
//            prefix = "aurora.event-bus",
//            name = "type",
//            havingValue = "redis"
//    )
//    public IntegrationEventBus redisDomainEventBus(
//            StringRedisTemplate stringRedisTemplate,
//            OutboxEventService outboxEventService) {
//        log.info("Creating Redis distributed event bus bean (type=redis)");
//
//        return new RedisEventBus(stringRedisTemplate, outboxEventService);
//    }

    /**
     * Configure NoOp distributed event bus as fallback
     *
     * 当没有配置Redis时，创建一个空操作的分布式事件总线
     * 确保InMemoryDomainEventBus总是有一个有效的DistributedDomainEventBus依赖
     */
    @Bean
    @ConditionalOnMissingBean(IntegrationEventBus.class)
    public IntegrationEventBus noOpIntegrationEventBus() {
        log.info("Creating NoOp distributed event bus as fallback");
        return new NoOpIntegrationEventBus();
    }

    /**
     * 统一事件总线门面
     * 标记为 @Primary，优先注入
     */
    @Bean
    @Primary
    @ConditionalOnMissingBean
    public EventBus eventBus(DomainEventBus domainEventBus, IntegrationEventBus integrationEventBus) {
        return new SimpleEventBusManager(domainEventBus, integrationEventBus);
    }
}
