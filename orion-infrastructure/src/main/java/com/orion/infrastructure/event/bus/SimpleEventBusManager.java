package com.orion.infrastructure.event.bus;

import com.orion.core.event.bus.DomainEventBus;
import com.orion.core.event.bus.EventBus;
import com.orion.core.event.bus.IntegrationEventBus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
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
