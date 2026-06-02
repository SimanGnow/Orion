package com.orion.starter.autoconfigure;

import com.orion.api.event.EventProcessingMode;
import com.orion.core.event.EventProcessingStrategy;
import com.orion.core.event.bus.DomainEventBus;
import com.orion.core.event.bus.EventBus;
import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.core.event.domain.EventHandlerInvoker;
import com.orion.core.event.process.AsyncEventProcessingStrategy;
import com.orion.core.event.process.DirectEventProcessingStrategy;
import com.orion.infrastructure.event.bus.InMemoryEventBus;
import com.orion.infrastructure.event.bus.NoOpIntegrationEventBus;
import com.orion.infrastructure.event.bus.SimpleEventBusManager;
import com.orion.spring.event.process.AsyncEventBusProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.util.EnumMap;

/**
 * @author siman
 * @since 2024/6/1
 */
@Slf4j
@EnableConfigurationProperties(AsyncEventBusProperties.class)
public class EventBusConfig {

    /**
     * P1-4 扩展入口：仅支持替换顶层 {@link com.orion.event.bus.EventBus}。
     * <p>替换单独的 channel bean（DomainEventBus / IntegrationEventBus）
     * 需要反转 shim extends 链（new extends old），属 P2 架构变更。</p>
     */
    @Bean
    @Primary
    @ConditionalOnMissingBean(com.orion.event.bus.EventBus.class)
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
    public AsyncEventProcessingStrategy asyncEventProcessingStrategy(AsyncEventBusProperties props) {
        return new AsyncEventProcessingStrategy(
                props.getShardCount(),
                props.getQueueCapacity(),
                props.getThreadNamePrefix(),
                props.getShutdownAwait()
        );
    }

    @Bean
    @ConditionalOnMissingBean(com.orion.event.bus.IntegrationEventBus.class)
    public IntegrationEventBus noOpIntegrationEventBus() {
        log.info("Creating NoOp distributed event bus as fallback");
        return new NoOpIntegrationEventBus();
    }

    /**
     * P1-4 扩展入口：注入新 channel 类型构造顶层组合；
     * 默认 shim 满足 old&nbsp;extends&nbsp;new，下转型安全。
     */
    @Bean
    @Primary
    @ConditionalOnMissingBean(com.orion.event.bus.EventBus.class)
    public EventBus eventBus(
            com.orion.event.bus.DomainEventBus newDomainBus,
            com.orion.event.bus.IntegrationEventBus newIntegrationBus) {
        DomainEventBus domainBus = (DomainEventBus) newDomainBus;
        IntegrationEventBus integrationBus = (IntegrationEventBus) newIntegrationBus;
        return new SimpleEventBusManager(domainBus, integrationBus);
    }
}
