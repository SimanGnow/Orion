package com.orion.starter.autoconfigure;

import com.orion.core.event.DomainEventHandler;
import com.orion.core.event.IntegrationHandler;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.infrastructure.event.domain.EventHandlerInvoker;
import com.orion.infrastructure.event.integration.IntegrationEventHandlerInvoker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

import java.util.List;

@Slf4j
@RequiredArgsConstructor
public class EventHandlerConfig {

    /**
     * 配置事件处理组件
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "orion.event.bus", name = "enabled", havingValue = "true", matchIfMissing = true)
    public EventHandlerInvoker eventHandlerInvoker() {
        log.info("Configuring event handling component");
        return new EventHandlerInvoker();
    }

    @Bean
    @ConditionalOnMissingBean
    public IntegrationEventHandlerInvoker integrationEventHandlerInvoker(
            ReceivedEventRepository receivedEventRepository) {
        log.info("Configuring IntegrationEventHandlerInvoker");
        return new IntegrationEventHandlerInvoker(receivedEventRepository);
    }


    /**
     * Event handler registrar
     */
    @Bean
    @ConditionalOnMissingBean
    public EventHandlerRegistrar eventHandlerRegistrar(List<DomainEventHandler<?>> eventHandlers,
                                                       EventHandlerInvoker eventHandlerInvoker,
                                                       List<IntegrationHandler<?>> integrationHandlers,
                                                       IntegrationEventHandlerInvoker integrationEventHandlerInvoker) {
        return new EventHandlerRegistrar(eventHandlers, eventHandlerInvoker,integrationHandlers,integrationEventHandlerInvoker);
    }

    /**
     * Event handler registrar
     * Responsible for registering event handlers at the appropriate time
     */
    @Slf4j
    @RequiredArgsConstructor
    public static class EventHandlerRegistrar implements SmartInitializingSingleton {
        private final List<DomainEventHandler<?>> eventHandlers;
        private final EventHandlerInvoker eventHandlerInvoker;
        private final List<IntegrationHandler<?>> integrationHandlers;
        private final IntegrationEventHandlerInvoker integrationEventHandlerInvoker;

        @Override
        public void afterSingletonsInstantiated() {
            eventHandlers.forEach(eventHandlerInvoker::registerHandler);
            integrationHandlers.forEach(integrationEventHandlerInvoker::registerHandler);
        }
    }
}