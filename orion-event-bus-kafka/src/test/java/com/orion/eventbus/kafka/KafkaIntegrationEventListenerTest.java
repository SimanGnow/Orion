package com.orion.eventbus.kafka;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.IntegrationEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.kafka.codec.KafkaIntegrationEventDeserializer;
import com.orion.eventbus.kafka.codec.KafkaReceivedEventDeserializer;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KafkaIntegrationEventListenerTest {

    private static final String TOPIC = "orders.created";
    private static final String ENVELOPE =
            "{\"eventId\":\"event-1\",\"timestamp\":\"2026-07-11T01:02:03Z\","
                    + "\"payload\":{\"id\":\"payload-id\",\"topic\":\"orders.created\"}}";
    private static final String CANONICAL_ENVELOPE =
            "{\"eventId\":\"event-1\",\"timestamp\":\"2026-07-11T01:02:03Z\","
                    + "\"eventType\":\"order.created.v1\",\"schemaVersion\":1,"
                    + "\"topic\":\"orders.created\",\"partitionKey\":\"key\","
                    + "\"originConsumerId\":null,\"payload\":{\"id\":\"event-1\"}}";

    @Test
    void headerlessCanonicalPureDomainEventAcknowledgesAfterNeutralConsume() {
        PureEvent payload = new PureEvent("event-1");
        AtomicReference<ReceivedEventEnvelope<?>> consumed = new AtomicReference<>();
        CountingAcknowledgment acknowledgment = new CountingAcknowledgment();
        KafkaIntegrationEventListener listener = listener(payload, consumed::set);

        listener.onMessage(new ConsumerRecord<>(TOPIC, 0, 42L, "key", CANONICAL_ENVELOPE), acknowledgment);

        assertThat(consumed.get().payload()).isSameAs(payload);
        assertThat(acknowledgment.count).hasValue(1);
    }

    @Test
    void successfulConsumeAcknowledgesExactlyOnce() {
        TestEvent payload = new TestEvent();
        AtomicReference<ReceivedEventEnvelope<?>> consumed = new AtomicReference<>();
        CountingAcknowledgment acknowledgment = new CountingAcknowledgment();
        KafkaIntegrationEventListener listener = listener(payload, consumed::set);

        listener.onMessage(record(), acknowledgment);

        assertThat(consumed.get().getPayload()).isSameAs(payload);
        assertThat(acknowledgment.count).hasValue(1);
    }

    @Test
    void nullTypedPayloadThrowsAndDoesNotAcknowledge() {
        AtomicInteger consumeCalls = new AtomicInteger();
        CountingAcknowledgment acknowledgment = new CountingAcknowledgment();
        KafkaIntegrationEventListener listener = listener(null, data -> consumeCalls.incrementAndGet());

        assertThatThrownBy(() -> listener.onMessage(record(), acknowledgment))
                .isInstanceOf(KafkaIntegrationEventConsumptionException.class)
                .hasMessageContaining(TOPIC)
                .hasMessageContaining("42");

        assertThat(consumeCalls).hasValue(0);
        assertThat(acknowledgment.count).hasValue(0);
    }

    @Test
    void consumerFailurePropagatesAndDoesNotAcknowledge() {
        CountingAcknowledgment acknowledgment = new CountingAcknowledgment();
        IllegalStateException failure = new IllegalStateException("handler failed");
        KafkaIntegrationEventListener listener = listener(new TestEvent(), data -> {
            throw failure;
        });

        assertThatThrownBy(() -> listener.onMessage(record(), acknowledgment))
                .isSameAs(failure);
        assertThat(acknowledgment.count).hasValue(0);
    }

    private static KafkaIntegrationEventListener listener(
            DomainEvent decodedPayload,
            ReceivedEventConsumer consumer) {
        EventJsonCodec codec = new FixedPayloadCodec(decodedPayload);
        return new KafkaIntegrationEventListener(
                consumer,
                topic -> TOPIC.equals(topic) ? TestEvent.class : null,
                new KafkaReceivedEventDeserializer(
                        codec,
                        new KafkaEventBusProperties(),
                        new KafkaIntegrationEventDeserializer(codec)));
    }

    private static ConsumerRecord<String, String> record() {
        return new ConsumerRecord<>(TOPIC, 0, 42L, "key", ENVELOPE);
    }

    static final class CountingAcknowledgment implements Acknowledgment {
        final AtomicInteger count = new AtomicInteger();

        @Override
        public void acknowledge() {
            count.incrementAndGet();
        }
    }

    static final class FixedPayloadCodec implements EventJsonCodec {
        private final DomainEvent payload;

        FixedPayloadCodec(DomainEvent payload) {
            this.payload = payload;
        }

        @Override
        public String encode(Object event) {
            throw new UnsupportedOperationException();
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T decode(String json, Class<T> type) {
            return (T) payload;
        }

        @Override
        public Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object decodeToLatest(String json, String eventType, int fromVersion) {
            return payload;
        }
    }

    static final class TestEvent implements IntegrationEvent {
        @Override public String getTopic() { return TOPIC; }
        @Override public String getId() { return "test-event"; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    record PureEvent(String id) implements DomainEvent {
        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }
}
