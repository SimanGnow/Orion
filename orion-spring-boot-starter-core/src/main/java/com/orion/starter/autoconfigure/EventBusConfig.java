package com.orion.starter.autoconfigure;

import com.orion.api.event.EventProcessingMode;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.Filter;
import com.orion.core.event.process.AsyncEventProcessingStrategy;
import com.orion.core.event.process.DirectEventProcessingStrategy;
import com.orion.event.bus.EventBus;
import com.orion.event.core.EventProcessingStrategy;
import com.orion.event.core.delivery.DurableEventPublisher;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.eventbus.inmemory.InMemoryEventBus;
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
    @ConditionalOnMissingBean(com.orion.event.core.domain.EventDispatcher.class)
    public com.orion.event.core.domain.EventDispatcher eventDispatcher(EventHandlerInvoker eventHandlerInvoker,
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
    @Primary
    @ConditionalOnMissingBean(com.orion.event.bus.EventBus.class)
    @Deprecated(forRemoval = true)
    public EventBus eventBus(
                             ObjectProvider<DurableEventPublisher> durableEventPublisherProvider) {
        return event -> {
            DurableEventPublisher publisher = durableEventPublisherProvider.getIfAvailable();
            if (publisher == null) {
                throw new IllegalStateException("durable event publishing is not configured");
            }
            publisher.publish(event, com.orion.event.core.delivery.DomainEventDataSnapshot.from(event));
        };
    }
}
