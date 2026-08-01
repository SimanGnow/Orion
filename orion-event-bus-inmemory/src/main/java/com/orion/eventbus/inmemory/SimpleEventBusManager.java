package com.orion.eventbus.inmemory;

import com.orion.api.event.DomainEvent;
import com.orion.event.bus.DomainEventBus;
import com.orion.event.bus.EventBus;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.DurableEventPublisher;

import java.util.Objects;
import java.util.function.Supplier;

public class SimpleEventBusManager implements EventBus {

    private final DomainEventBus domainEventBus;
    private final IntegrationEventBus integrationEventBus;
    private final Supplier<DurableEventPublisher> durableEventPublisherSupplier;

    /** Retains the U1–U4 construction shape; {@link #publish(DomainEvent)} fails loudly without durable wiring. */
    public SimpleEventBusManager(DomainEventBus domainEventBus, IntegrationEventBus integrationEventBus) {
        this(domainEventBus, integrationEventBus, () -> null);
    }

    public SimpleEventBusManager(
            DomainEventBus domainEventBus,
            IntegrationEventBus integrationEventBus,
            DurableEventPublisher durableEventPublisher) {
        this(domainEventBus, integrationEventBus, () -> durableEventPublisher);
    }

    /**
     * Defers durable capability lookup so starter-core can be created before starter-JPA contributes its beans.
     * A named factory avoids making existing three-argument calls with a {@code null} durable publisher ambiguous.
     */
    public static SimpleEventBusManager withDurablePublisherSupplier(
            DomainEventBus domainEventBus,
            IntegrationEventBus integrationEventBus,
            Supplier<DurableEventPublisher> durableEventPublisherSupplier) {
        return new SimpleEventBusManager(domainEventBus, integrationEventBus, durableEventPublisherSupplier);
    }

    private SimpleEventBusManager(
            DomainEventBus domainEventBus,
            IntegrationEventBus integrationEventBus,
            Supplier<DurableEventPublisher> durableEventPublisherSupplier) {
        this.domainEventBus = domainEventBus;
        this.integrationEventBus = integrationEventBus;
        this.durableEventPublisherSupplier = Objects.requireNonNull(
                durableEventPublisherSupplier, "durableEventPublisherSupplier must not be null");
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
        DurableEventPublisher durableEventPublisher = durableEventPublisherSupplier.get();
        if (durableEventPublisher == null) {
            throw new IllegalStateException("durable event publishing is not configured");
        }
        durableEventPublisher.publish(this, DomainEventDataSnapshot.from(event));
    }
}
