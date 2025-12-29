package com.orion.core.event.bus;


public interface EventBus {
    DomainEventBus domain();
    IntegrationEventBus integration();
}