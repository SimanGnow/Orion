package com.orion.eventbus.kafka;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.eventbus.kafka.codec.KafkaIntegrationEventDeserializer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KafkaIntegrationEventListenerTest {

    private static final String TOPIC = "orders.created";
    private static final String ENVELOPE =
            "{\"eventId\":\"event-1\",\"timestamp\":\"2026-07-11T01:02:03Z\","
                    + "\"payload\":{\"id\":\"payload-id\",\"topic\":\"orders.created\"}}";

    @Test
    void successfulConsumeAcknowledgesExactlyOnce() {
        TestEvent payload = new TestEvent();
        AtomicReference<IntegrationEventData<?>> consumed = new AtomicReference<>();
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
            IntegrationEvent decodedPayload,
            com.orion.event.core.integration.IntegrationEventConsumer consumer) {
        EventJsonCodec codec = new FixedPayloadCodec(decodedPayload);
        return new KafkaIntegrationEventListener(
                consumer,
                topic -> TOPIC.equals(topic) ? TestEvent.class : null,
                new KafkaIntegrationEventDeserializer(codec));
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
        private final IntegrationEvent payload;

        FixedPayloadCodec(IntegrationEvent payload) {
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
    }

    static final class TestEvent extends IntegrationEvent {
    }
}
