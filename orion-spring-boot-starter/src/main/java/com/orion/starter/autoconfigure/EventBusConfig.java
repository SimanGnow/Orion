package com.orion.starter.autoconfigure;

import com.orion.api.event.EventProcessingMode;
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
 * @author siman
 * @since 2024/6/1
 */
@Slf4j
@EnableConfigurationProperties(AsyncEventBusProperties.class)
public class EventBusConfig {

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
    public AsyncEventProcessingStrategy asyncEventProcessingStrategy(AsyncEventBusProperties asyncEventBusProperties) {
        return new AsyncEventProcessingStrategy(asyncEventBusProperties);
    }

    @Bean
    @ConditionalOnMissingBean(com.orion.event.bus.IntegrationEventBus.class)
    public IntegrationEventBus noOpIntegrationEventBus() {
        log.info("Creating NoOp distributed event bus as fallback");
        return new NoOpIntegrationEventBus();
    }

    @Bean
    @Primary
    @ConditionalOnMissingBean(com.orion.event.bus.EventBus.class)
    public EventBus eventBus(DomainEventBus domainEventBus, IntegrationEventBus integrationEventBus) {
        return new SimpleEventBusManager(domainEventBus, integrationEventBus);
    }
}
