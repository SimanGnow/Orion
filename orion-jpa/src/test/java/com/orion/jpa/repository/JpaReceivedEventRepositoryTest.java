package com.orion.jpa.repository;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.jpa.entity.ReceivedEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class JpaReceivedEventRepositoryTest {

    @Test
    void flushesNeutralReceiptBeforeHandlerDispatchCanBegin() {
        AtomicReference<ReceivedEvent> flushed = new AtomicReference<>();
        ReceivedEventJpaRepository delegate = capturingRepository(flushed);
        JpaReceivedEventRepository repository = new JpaReceivedEventRepository(delegate);
        SampleEvent event = new SampleEvent("evt-1");

        repository.save(eventData(event), "consumer-A");

        assertThat(flushed.get().getEventId()).isEqualTo("evt-1");
        assertThat(flushed.get().getConsumerId()).isEqualTo("consumer-A");
        assertThat(flushed.get().getEventClass()).isEqualTo(SampleEvent.class.getName());
    }

    private static ReceivedEventJpaRepository capturingRepository(AtomicReference<ReceivedEvent> flushed) {
        return (ReceivedEventJpaRepository) Proxy.newProxyInstance(
                ReceivedEventJpaRepository.class.getClassLoader(),
                new Class<?>[]{ReceivedEventJpaRepository.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("saveAndFlush")) {
                        ReceivedEvent event = (ReceivedEvent) args[0];
                        flushed.set(event);
                        return event;
                    }
                    if (method.getReturnType().equals(boolean.class)) {
                        return false;
                    }
                    return null;
                });
    }

    private static DomainEventEnvelope<SampleEvent> eventData(SampleEvent event) {
        return new DomainEventEnvelope<>() {
            @Override
            public String getEventId() {
                return event.getId();
            }

            @Override
            public SampleEvent getPayload() {
                return event;
            }

            @Override
            public Instant getTimestamp() {
                return event.getRaisedAt();
            }

            @Override
            public String getArId() {
                return event.getArId();
            }
        };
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
