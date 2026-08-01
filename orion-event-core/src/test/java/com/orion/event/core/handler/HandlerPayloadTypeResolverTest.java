package com.orion.event.core.handler;

import com.orion.api.event.DomainEvent;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.receive.ReceivedEventHandler;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HandlerPayloadTypeResolverTest {

    @Test
    void resolvesPayloadAcrossBothHandlerContractsAndGenericSuperclasses() {
        assertThat(HandlerPayloadTypeResolver.resolve(
                new SamplePayloadHandler(), DomainEventHandler.class))
                .isEqualTo(SampleEvent.class);
        assertThat(HandlerPayloadTypeResolver.resolve(
                new SampleEnvelopeHandler(), ReceivedEventHandler.class))
                .isEqualTo(SampleEvent.class);
    }

    @Test
    void rejectsHandlersWithoutAConcreteDomainEventPayload() {
        assertThatThrownBy(() -> HandlerPayloadTypeResolver.resolve(
                new Object(), DomainEventHandler.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DomainEventHandler")
                .hasMessageContaining(Object.class.getName());
    }

    private abstract static class PayloadHandler<E extends DomainEvent>
            implements DomainEventHandler<E> {
    }

    private static final class SamplePayloadHandler extends PayloadHandler<SampleEvent> {
        @Override
        public void handle(SampleEvent domainEvent) {
        }
    }

    private abstract static class EnvelopeHandler<E extends DomainEvent>
            implements ReceivedEventHandler<E> {
    }

    private static final class SampleEnvelopeHandler extends EnvelopeHandler<SampleEvent> {
        @Override
        public void handle(ReceivedEventEnvelope<SampleEvent> envelope) {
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
}
