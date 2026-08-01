package com.orion.event.core.domain;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.IntegrationEvent;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class EventHandlerRegistryTest {

    private static final String REGISTRY_FQN = "com.orion.event.core.domain.EventHandlerRegistry";

    @Test
    void exposesSharedPayloadRegistryContract() {
        assertThatCode(() -> {
            Class<?> registry = Class.forName(REGISTRY_FQN);

            assertThat(registry.getMethod("registerHandler", DomainEventHandler.class)).isNotNull();
            assertThat(registry.getMethod("registerHandler", Class.class, DomainEventHandler.class)).isNotNull();
            assertThat(registry.getMethod("dispatch", DomainEvent.class)).isNotNull();
        }).doesNotThrowAnyException();
    }

    @Test
    void resolvesAndDispatchesPureDomainAndLegacyIntegrationPayloads() {
        EventHandlerRegistry registry = new EventHandlerRegistry();
        AtomicInteger domainInvocations = new AtomicInteger();
        AtomicInteger integrationInvocations = new AtomicInteger();

        registry.registerHandler(new SampleEventHandler(domainInvocations));
        registry.registerHandler(new LegacyEventHandler(integrationInvocations));

        registry.dispatch(new SampleEvent("evt-domain"));
        registry.dispatch(new LegacyEvent("evt-integration"));

        assertThat(domainInvocations).hasValue(1);
        assertThat(integrationInvocations).hasValue(1);
    }

    @Test
    void sharedInvokersDispatchReceivedEnvelopeWithoutDuplicateRegistration() {
        EventHandlerRegistry registry = new EventHandlerRegistry();
        EventHandlerInvoker registrationSide = new EventHandlerInvoker(registry);
        EventHandlerInvoker dispatchSide = new EventHandlerInvoker(registry);
        AtomicInteger invocations = new AtomicInteger();
        SampleEvent event = new SampleEvent("evt-1");

        registrationSide.registerHandler(new SampleEventHandler(invocations));
        dispatchSide.handle(ReceivedEventEnvelope.canonical(
                event.getId(),
                event.getRaisedAt(),
                "sample.created",
                1,
                "samples",
                "sample-1",
                null,
                event,
                BrokerPosition.kafka("samples", 0, 7L)));

        assertThat(invocations).hasValue(1);
    }

    private static final class SampleEventHandler implements DomainEventHandler<SampleEvent> {
        private final AtomicInteger invocations;

        private SampleEventHandler(AtomicInteger invocations) {
            this.invocations = invocations;
        }

        @Override
        public void handle(SampleEvent domainEvent) {
            invocations.incrementAndGet();
        }
    }

    private static final class LegacyEventHandler implements DomainEventHandler<LegacyEvent> {
        private final AtomicInteger invocations;

        private LegacyEventHandler(AtomicInteger invocations) {
            this.invocations = invocations;
        }

        @Override
        public void handle(LegacyEvent domainEvent) {
            invocations.incrementAndGet();
        }
    }

    private record SampleEvent(String id) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-01T00:00:00Z");
        }
    }

    private record LegacyEvent(String id) implements IntegrationEvent {
        @Override
        public String getTopic() {
            return "legacy.events";
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-01T00:00:00Z");
        }
    }
}
