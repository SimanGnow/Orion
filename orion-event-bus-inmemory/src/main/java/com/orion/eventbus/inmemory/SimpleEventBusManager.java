package com.orion.eventbus.inmemory;

import com.orion.api.event.DomainEvent;
import com.orion.event.bus.DomainEventBus;
import com.orion.event.bus.EventBus;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.DurableEventPublisher;

public class SimpleEventBusManager implements EventBus {

    private final DomainEventBus domainEventBus;
    private final IntegrationEventBus integrationEventBus;
    private final DurableEventPublisher durableEventPublisher;

    /** Retains the U1–U4 construction shape; {@link #publish(DomainEvent)} fails loudly without durable wiring. */
    public SimpleEventBusManager(DomainEventBus domainEventBus, IntegrationEventBus integrationEventBus) {
        this(domainEventBus, integrationEventBus, null);
    }

    public SimpleEventBusManager(
            DomainEventBus domainEventBus,
            IntegrationEventBus integrationEventBus,
            DurableEventPublisher durableEventPublisher) {
        this.domainEventBus = domainEventBus;
        this.integrationEventBus = integrationEventBus;
        this.durableEventPublisher = durableEventPublisher;
    }

    @Override
    public DomainEventBus domain() {
        return domainEventBus;
    }

    @Override
    public IntegrationEventBus integration() {
        return integrationEventBus;
    }

    @Override
    public void publish(DomainEvent event) {
        if (durableEventPublisher == null) {
            throw new IllegalStateException("durable event publishing is not configured");
        }
        durableEventPublisher.publish(this, DomainEventDataSnapshot.from(event));
    }
}
