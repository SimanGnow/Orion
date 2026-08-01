package com.orion.eventbus.kafka.codec;

import com.orion.api.event.IntegrationEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaIntegrationEventDeserializerTest {

    private static final String TOPIC = "orders.created";
    private static final String EVENT_TYPE = "order-created";
    private static final String PAYLOAD_JSON =
            "{\"id\":\"payload-id\",\"topic\":\"ignored-envelope-topic\",\"name\":\"order-1\"}";
    private static final String ENVELOPE =
            "{\"eventId\":\"event-1\",\"timestamp\":\"2026-07-11T01:02:03Z\",\"payload\":"
                    + PAYLOAD_JSON + "}";

    private RecordingCodec codec;
    private AtomicInteger resolverCalls;
    private IntegrationEventTypeResolver typeResolver;
    private KafkaIntegrationEventDeserializer deserializer;

    @BeforeEach
    void setUp() {
        codec = new RecordingCodec();
        resolverCalls = new AtomicInteger();
        typeResolver = topic -> {
            resolverCalls.incrementAndGet();
            return TOPIC.equals(topic) ? TestEvent.class : null;
        };
        deserializer = new KafkaIntegrationEventDeserializer(codec);
    }

    @Test
    void versionedRecordUsesDecodeToLatestAndReturnsTypedPayload() {
        TestEvent upgraded = new TestEvent();
        codec.upgradedPayload = upgraded;
        ConsumerRecord<String, String> record = record(ENVELOPE);
        addHeader(record, "eventType", EVENT_TYPE);
        addHeader(record, "schemaVersion", "1");

        KafkaReceivedIntegrationEventData data = deserializer.deserialize(record, typeResolver);

        assertThat(data.getPayload()).isSameAs(upgraded);
        assertThat(codec.upgradeCalls).isEqualTo(1);
        assertThat(codec.decodedJson).isEqualTo(PAYLOAD_JSON);
        assertThat(codec.eventType).isEqualTo(EVENT_TYPE);
        assertThat(codec.fromVersion).isEqualTo(1);
        assertThat(resolverCalls).hasValue(0);
    }

    @Test
    void legacyRecordResolvesRecordTopicAndUsesDecode() {
        TestEvent decoded = new TestEvent();
        codec.decodedPayload = decoded;

        KafkaReceivedIntegrationEventData data = deserializer.deserialize(record(ENVELOPE), typeResolver);

        assertThat(data.getPayload()).isSameAs(decoded);
        assertThat(resolverCalls).hasValue(1);
        assertThat(codec.decodeCalls).isEqualTo(1);
        assertThat(codec.decodedJson).isEqualTo(PAYLOAD_JSON);
        assertThat(codec.decodedType).isEqualTo(TestEvent.class);
        assertThat(codec.upgradeCalls).isZero();
    }

    @Test
    void versionedDecodeFailureDoesNotFallBackToLegacy() {
        codec.upgradeFailure = new IllegalStateException("missing upgrader");
        ConsumerRecord<String, String> record = record(ENVELOPE);
        addHeader(record, "eventType", EVENT_TYPE);
        addHeader(record, "schemaVersion", "1");

        KafkaReceivedIntegrationEventData data = deserializer.deserialize(record, typeResolver);

        assertThat(data.getPayload()).isNull();
        assertThat(codec.upgradeCalls).isEqualTo(1);
        assertThat(codec.decodeCalls).isZero();
        assertThat(resolverCalls).hasValue(0);
    }

    @Test
    void incompleteVersionHeadersUseLegacyPath() {
        TestEvent decoded = new TestEvent();
        codec.decodedPayload = decoded;
        ConsumerRecord<String, String> record = record(ENVELOPE);
        addHeader(record, "eventType", EVENT_TYPE);

        KafkaReceivedIntegrationEventData data = deserializer.deserialize(record, typeResolver);

        assertThat(data.getPayload()).isSameAs(decoded);
        assertThat(codec.decodeCalls).isEqualTo(1);
        assertThat(codec.upgradeCalls).isZero();
    }

    @Test
    void metadataComesFromEnvelopeAndKafkaTopic() {
        codec.decodedPayload = new TestEvent();

        KafkaReceivedIntegrationEventData data = deserializer.deserialize(record(ENVELOPE), typeResolver);

        assertThat(data.getEventId()).isEqualTo("event-1");
        assertThat(data.getTimestamp()).isEqualTo(Instant.parse("2026-07-11T01:02:03Z"));
        assertThat(data.getTopic()).isEqualTo(TOPIC);
        assertThat(data.getType()).isEqualTo(IntegrationEvent.class);
    }

    @Test
    void prefixedRecordResolvesLogicalTopic() {
        codec.decodedPayload = new TestEvent();
        deserializer = new KafkaIntegrationEventDeserializer(codec, "orion.");
        ConsumerRecord<String, String> record =
                new ConsumerRecord<>("orion." + TOPIC, 0, 42L, "key", ENVELOPE);

        KafkaReceivedIntegrationEventData data = deserializer.deserialize(record, typeResolver);

        assertThat(data.getTopic()).isEqualTo(TOPIC);
        assertThat(data.getPayload()).isInstanceOf(TestEvent.class);
        assertThat(resolverCalls).hasValue(1);
    }

    @Test
    void nullValuedVersionHeaderFallsBackToLegacyWithoutNpe() {
        TestEvent decoded = new TestEvent();
        codec.decodedPayload = decoded;
        ConsumerRecord<String, String> record = record(ENVELOPE);
        record.headers().add(EVENT_TYPE_HEADER, null);
        addHeader(record, SCHEMA_VERSION_HEADER, "1");

        KafkaReceivedIntegrationEventData data = deserializer.deserialize(record, typeResolver);

        assertThat(data.getPayload()).isSameAs(decoded);
        assertThat(codec.decodeCalls).isEqualTo(1);
        assertThat(codec.upgradeCalls).isZero();
    }

    @Test
    void resolverReturningApiEventClassDecodesWithoutImplementationBaseDependency() {
        IntegrationEventTypeResolver apiOnlyResolver = topic -> ApiOnlyEvent.class;
        ApiOnlyEvent decoded = new ApiOnlyEvent();
        codec.decodedPayload = decoded;

        KafkaReceivedIntegrationEventData data = deserializer.deserialize(record(ENVELOPE), apiOnlyResolver);

        assertThat(data.getPayload()).isSameAs(decoded);
        assertThat(codec.decodeCalls).isEqualTo(1);
        assertThat(codec.decodedType).isEqualTo(ApiOnlyEvent.class);
    }

    private static ConsumerRecord<String, String> record(String value) {
        return new ConsumerRecord<>(TOPIC, 0, 42L, "key", value);
    }

    private static void addHeader(ConsumerRecord<String, String> record, String name, String value) {
        record.headers().add(name, value.getBytes(StandardCharsets.UTF_8));
    }

    static final String EVENT_TYPE_HEADER = "eventType";
    static final String SCHEMA_VERSION_HEADER = "schemaVersion";

    static final class RecordingCodec implements EventJsonCodec {
        Object decodedPayload;
        Object upgradedPayload;
        RuntimeException upgradeFailure;
        String decodedJson;
        Class<?> decodedType;
        String eventType;
        int fromVersion;
        int decodeCalls;
        int upgradeCalls;

        @Override
        public String encode(Object event) {
            throw new UnsupportedOperationException();
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T decode(String json, Class<T> type) {
            decodeCalls++;
            decodedJson = json;
            decodedType = type;
            return (T) decodedPayload;
        }

        @Override
        public Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object decodeToLatest(String json, String eventType, int fromVersion) {
            upgradeCalls++;
            decodedJson = json;
            this.eventType = eventType;
            this.fromVersion = fromVersion;
            if (upgradeFailure != null) {
                throw upgradeFailure;
            }
            return upgradedPayload;
        }
    }

    static final class TestEvent implements IntegrationEvent {
        @Override public String getTopic() { return TOPIC; }
        @Override public String getId() { return "test-event"; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    /** 仅实现 API 契约的事件——U4 legacy 解码不再要求实现基类。 */
    static final class ApiOnlyEvent implements IntegrationEvent {
        @Override
        public String getTopic() {
            return TOPIC;
        }

        @Override
        public String getId() {
            return "api-only";
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.EPOCH;
        }
    }
}
