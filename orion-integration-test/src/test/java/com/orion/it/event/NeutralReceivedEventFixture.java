package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

final class NeutralReceivedEventFixture {

    private NeutralReceivedEventFixture() {
    }

    static Event event() {
        return new Event("neutral-" + UUID.randomUUID(), Instant.now());
    }

    static ReceivedEventEnvelope<Event> envelope(Event event) {
        return ReceivedEventEnvelope.canonical(
                event.getId(),
                event.getRaisedAt(),
                "neutral.received",
                1,
                "neutral-received",
                event.getId(),
                null,
                event,
                BrokerPosition.kafka("neutral-received", 0, 1L));
    }

    static EventHandlerRegistry registryWithCountingHandler(AtomicInteger count) {
        EventHandlerRegistry registry = new EventHandlerRegistry();
        registry.registerHandler(new CountingHandler(count));
        return registry;
    }

    record Event(String id, Instant raisedAt) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }
    }

    private static final class CountingHandler implements DomainEventHandler<Event> {
        private final AtomicInteger count;

        private CountingHandler(AtomicInteger count) {
            this.count = count;
        }

        @Override
        public void handle(Event domainEvent) {
            count.incrementAndGet();
        }
    }
}
