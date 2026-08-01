package com.orion.starter.autoconfigure;

import com.orion.api.event.EventProcessingMode;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.Filter;
import com.orion.core.event.process.AsyncEventProcessingStrategy;
import com.orion.core.event.process.DirectEventProcessingStrategy;
import com.orion.event.bus.DomainEventBus;
import com.orion.event.bus.EventBus;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.EventProcessingStrategy;
import com.orion.event.core.delivery.DurableEventPublisher;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.eventbus.inmemory.InMemoryEventBus;
import com.orion.eventbus.inmemory.NoOpIntegrationEventBus;
import com.orion.eventbus.inmemory.SimpleEventBusManager;
import com.orion.starter.properties.AsyncEventBusProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.util.EnumMap;
import java.util.List;

/**
 * @author siman
 * @since 2024/6/1
 */
@Slf4j
@EnableConfigurationProperties(AsyncEventBusProperties.class)
public class EventBusConfig {

    @Bean
    @Primary
    @ConditionalOnMissingBean(com.orion.event.bus.DomainEventBus.class)
    public DomainEventBus domainEventBus(EventHandlerInvoker eventHandlerInvoker,
                                         AsyncEventProcessingStrategy asyncStrategy,
                                         List<Filter<? extends Exchange<?>>> filters) {
        EnumMap<EventProcessingMode, EventProcessingStrategy> strategies =
                new EnumMap<>(EventProcessingMode.class);
        strategies.put(EventProcessingMode.SYNC, DirectEventProcessingStrategy.INSTANCE);
        strategies.put(EventProcessingMode.ASYNC, asyncStrategy);
        strategies.put(EventProcessingMode.AUTO, DirectEventProcessingStrategy.INSTANCE);

        return new InMemoryEventBus(eventHandlerInvoker, strategies, filters);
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

    @Bean
    @Primary
    @ConditionalOnMissingBean(com.orion.event.bus.EventBus.class)
    public EventBus eventBus(DomainEventBus domainBus,
                             IntegrationEventBus integrationBus,
                             ObjectProvider<DurableEventPublisher> durableEventPublisherProvider) {
        return SimpleEventBusManager.withDurablePublisherSupplier(
                domainBus,
                integrationBus,
                durableEventPublisherProvider::getIfAvailable);
    }
}
