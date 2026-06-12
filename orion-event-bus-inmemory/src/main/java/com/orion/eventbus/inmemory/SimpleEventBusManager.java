package com.orion.eventbus.inmemory;

import com.orion.event.bus.DomainEventBus;
import com.orion.event.bus.EventBus;
import com.orion.event.bus.IntegrationEventBus;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class SimpleEventBusManager implements EventBus {

    private final DomainEventBus domainEventBus;
    private final IntegrationEventBus integrationEventBus;

    @Override
    public DomainEventBus domain() {
        return domainEventBus;
    }

    @Override
    public IntegrationEventBus integration() {
        return integrationEventBus;
    }
}
