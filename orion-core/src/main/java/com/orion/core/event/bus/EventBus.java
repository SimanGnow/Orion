package com.orion.core.event.bus;

import org.springframework.stereotype.Component;

@Component
public interface EventBus {
    DomainEventBus domain();
    IntegrationEventBus integration();
}