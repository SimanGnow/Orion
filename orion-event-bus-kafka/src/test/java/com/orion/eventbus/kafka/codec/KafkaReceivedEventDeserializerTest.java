package com.orion.eventbus.kafka.codec;

import com.orion.api.event.DomainEvent;
import com.orion.event.codec.gson.GsonEventJsonCodec;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KafkaReceivedEventDeserializerTest {

    private static final String TYPE = "u7.kafka.event";
    private static final String BODY = "{\"eventId\":\"e1\",\"timestamp\":\"2026-01-02T03:04:05Z\","
            + "\"eventType\":\"" + TYPE + "\",\"schemaVersion\":1,\"topic\":\"orders\","
            + "\"partitionKey\":\"aggregate-1\",\"originConsumerId\":null,"
            + "\"payload\":{\"id\":\"e1\",\"raisedAt\":\"2026-01-02T03:04:05Z\"}}";

    @Test
    void derivesCanonicalKafkaPositionAndTypedPayload() {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();
        registry.register(TYPE, 1, KafkaEvent.class);
        KafkaReceivedEventDeserializer deserializer = new KafkaReceivedEventDeserializer(
                new GsonEventJsonCodec(null, registry), properties());

        ReceivedEventEnvelope<? extends DomainEvent> envelope = deserializer.deserialize(
                new ConsumerRecord<>("prod.orders", 3, 42L, "aggregate-1", BODY));

        assertThat(envelope.eventId()).isEqualTo("e1");
        assertThat(envelope.payload()).isInstanceOf(KafkaEvent.class);
        assertThat(envelope.brokerPosition()).isEqualTo(new BrokerPosition(
                "kafka:prod.orders:3", "42", BrokerPosition.Kind.KAFKA_OFFSET));
    }

    @Test
    void rejectsNullRecord() {
        assertThatThrownBy(() -> new KafkaReceivedEventDeserializer(
                failingCodec(new AtomicInteger()), properties()).deserialize(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Kafka record must not be null");
    }

    @Test
    void topicAndKeyMismatchStopBeforeTypedDecode() {
        for (ConsumerRecord<String, String> record : java.util.List.of(
                new ConsumerRecord<>("prod.other", 0, 1L, "aggregate-1", BODY),
                new ConsumerRecord<>("prod.orders", 0, 1L, "other-key", BODY))) {
            AtomicInteger calls = new AtomicInteger();
            KafkaReceivedEventDeserializer deserializer = new KafkaReceivedEventDeserializer(
                    failingCodec(calls), properties());

            assertThatThrownBy(() -> deserializer.deserialize(record))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Kafka record does not match canonical topic/key");
            assertThat(calls).hasValue(0);
        }
    }

    @Test
    void payloadShapeFailurePrecedesBrokerMismatch() {
        AtomicInteger calls = new AtomicInteger();
        KafkaReceivedEventDeserializer deserializer = new KafkaReceivedEventDeserializer(
                failingCodec(calls), properties());
        String invalid = BODY.replace(
                "{\"id\":\"e1\",\"raisedAt\":\"2026-01-02T03:04:05Z\"}", "[]");

        assertThatThrownBy(() -> deserializer.deserialize(
                new ConsumerRecord<>("prod.other", 0, 1L, "other-key", invalid)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("payload must be a JSON object");
        assertThat(calls).hasValue(0);
    }

    private static KafkaEventBusProperties properties() {
        KafkaEventBusProperties properties = new KafkaEventBusProperties();
        properties.setTopicPrefix("prod.");
        return properties;
    }

    private static EventJsonCodec failingCodec(AtomicInteger calls) {
        return new EventJsonCodec() {
            @Override
            public String encode(Object event) {
                return "";
            }

            @Override
            public <T> T decode(String json, Class<T> type) {
                return null;
            }

            @Override
            public Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion) {
                return null;
            }

            @Override
            public Object decodeToLatest(String json, String eventType, int fromVersion) {
                calls.incrementAndGet();
                throw new IllegalStateException("typed decode must not run");
            }
        };
    }

    public static final class KafkaEvent implements DomainEvent {
        private String id;
        private Instant raisedAt;

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }
    }
}
