package com.orion.it.kafka;

import com.google.gson.JsonParser;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.kafka.codec.KafkaIntegrationEventDeserializer;
import com.orion.eventbus.kafka.codec.KafkaReceivedEventDeserializer;
import com.orion.eventbus.kafka.codec.KafkaReceivedIntegrationEventData;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import com.orion.eventbus.redis.codec.IntegrationEventDeserializer;
import com.orion.eventbus.redis.codec.ReceivedIntegrationEventData;
import com.orion.eventbus.redis.codec.RedisReceivedEventDeserializer;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KafkaRedisDeserializerParityTest {

    private static final String EVENT_TYPE = "k3-order";
    private static final String TOPIC = "k3.orders";
    private static final String PAYLOAD =
            "{\"orderId\":\"order-1\",\"topic\":\"" + TOPIC + "\"}";
    private static final String CANONICAL_TYPE = "u4.pure-order";

    @Test
    void headerlessCanonicalBodyProducesEqualLogicalFieldsAndAdapterSpecificPositions() {
        DefaultEventTypeRegistry kafkaRegistry = new DefaultEventTypeRegistry();
        kafkaRegistry.register(CANONICAL_TYPE, 1, CanonicalPureEvent.class);
        DefaultEventTypeRegistry redisRegistry = new DefaultEventTypeRegistry();
        redisRegistry.register(CANONICAL_TYPE, 1, CanonicalPureEvent.class);
        EventJsonCodec kafkaCodec = new com.orion.eventbus.kafka.codec.GsonEventJsonCodec(null, kafkaRegistry);
        EventJsonCodec redisCodec = new com.orion.eventbus.redis.codec.GsonEventJsonCodec(null, redisRegistry);

        KafkaEventBusProperties kafkaProperties = new KafkaEventBusProperties();
        kafkaProperties.setTopicPrefix("orion.");
        KafkaReceivedEventDeserializer kafka = new KafkaReceivedEventDeserializer(
                kafkaCodec,
                kafkaProperties,
                new KafkaIntegrationEventDeserializer(kafkaCodec, "orion."));
        RedisStreamProperties redisProperties = new RedisStreamProperties();
        RedisReceivedEventDeserializer redis = new RedisReceivedEventDeserializer(
                redisCodec,
                redisProperties,
                new IntegrationEventDeserializer(redisCodec));

        String json = canonicalEnvelope();
        ConsumerRecord<String, String> kafkaRecord =
                new ConsumerRecord<>("orion." + TOPIC, 3, 17L, "order-1", json);
        ReceivedEventEnvelope<?> kafkaData = kafka.deserialize(kafkaRecord, topic -> {
            throw new AssertionError("canonical Kafka must not use legacy resolver");
        });
        ReceivedEventEnvelope<?> redisData = redis.deserialize(
                json, redisProperties.buildStreamKey(TOPIC), "1754000000000-2", topic -> {
                    throw new AssertionError("canonical Redis must not use legacy resolver");
                });

        assertThat(kafkaData.eventId()).isEqualTo(redisData.eventId()).isEqualTo("event-canonical");
        assertThat(kafkaData.timestamp()).isEqualTo(redisData.timestamp());
        assertThat(kafkaData.eventType()).isEqualTo(redisData.eventType()).isEqualTo(CANONICAL_TYPE);
        assertThat(kafkaData.schemaVersion()).isEqualTo(redisData.schemaVersion()).isEqualTo(1);
        assertThat(kafkaData.topic()).isEqualTo(redisData.topic()).isEqualTo(TOPIC);
        assertThat(kafkaData.partitionKey()).isEqualTo(redisData.partitionKey()).isEqualTo("order-1");
        assertThat(kafkaData.originConsumerId()).isEqualTo(redisData.originConsumerId()).isEqualTo("origin-A");
        assertThat(kafkaData.payload()).isInstanceOf(CanonicalPureEvent.class);
        assertThat(redisData.payload()).isInstanceOf(CanonicalPureEvent.class);
        assertThat(kafkaData.brokerPosition()).isEqualTo(BrokerPosition.kafka("orion." + TOPIC, 3, 17L));
        assertThat(redisData.brokerPosition()).isEqualTo(
                BrokerPosition.redis(redisProperties.buildStreamKey(TOPIC), "1754000000000-2"));
    }

    @Test
    void malformedCanonicalMatrixFailsClosedOnBothAdaptersWithoutLegacyFallback() {
        DefaultEventTypeRegistry kafkaRegistry = new DefaultEventTypeRegistry();
        kafkaRegistry.register(CANONICAL_TYPE, 1, CanonicalPureEvent.class);
        DefaultEventTypeRegistry redisRegistry = new DefaultEventTypeRegistry();
        redisRegistry.register(CANONICAL_TYPE, 1, CanonicalPureEvent.class);
        EventJsonCodec kafkaCodec = new com.orion.eventbus.kafka.codec.GsonEventJsonCodec(null, kafkaRegistry);
        EventJsonCodec redisCodec = new com.orion.eventbus.redis.codec.GsonEventJsonCodec(null, redisRegistry);
        KafkaEventBusProperties kafkaProperties = new KafkaEventBusProperties();
        kafkaProperties.setTopicPrefix("orion.");
        KafkaReceivedEventDeserializer kafka = new KafkaReceivedEventDeserializer(
                kafkaCodec, kafkaProperties,
                new KafkaIntegrationEventDeserializer(kafkaCodec, "orion."));
        RedisStreamProperties redisProperties = new RedisStreamProperties();
        RedisReceivedEventDeserializer redis = new RedisReceivedEventDeserializer(
                redisCodec, redisProperties, new IntegrationEventDeserializer(redisCodec));

        String canonical = canonicalEnvelope();
        List<String> malformed = List.of(
                canonical.replace("\"eventId\":\"event-canonical\",", ""),
                canonical.replace("\"eventType\":\"" + CANONICAL_TYPE + "\",", ""),
                canonical.replace("\"schemaVersion\":1,", ""),
                canonical.replace("\"topic\":\"" + TOPIC + "\",", ""),
                canonical.replace("\"timestamp\":\"2026-08-01T01:02:03Z\",", ""),
                canonical.replace("\"payload\":{\"id\":\"event-canonical\","
                        + "\"raisedAt\":\"2026-08-01T01:00:00Z\"}", "\"payload\":null"),
                canonical.replace("\"schemaVersion\":1", "\"schemaVersion\":0"),
                canonical.replace("\"partitionKey\":\"order-1\"", "\"partitionKey\":null"),
                canonical.replace("2026-08-01T01:02:03Z", "not-an-instant"),
                canonical.replace("\"originConsumerId\":\"origin-A\"", "\"originConsumerId\":42"),
                canonical.replace(CANONICAL_TYPE, "unknown.canonical.type"));

        for (String json : malformed) {
            AtomicInteger kafkaLegacyCalls = new AtomicInteger();
            AtomicInteger redisLegacyCalls = new AtomicInteger();
            ConsumerRecord<String, String> record =
                    new ConsumerRecord<>("orion." + TOPIC, 3, 17L, "order-1", json);

            assertThatThrownBy(() -> kafka.deserialize(record, topic -> {
                kafkaLegacyCalls.incrementAndGet();
                return PlainOrder.class;
            })).isInstanceOf(RuntimeException.class);
            assertThatThrownBy(() -> redis.deserialize(
                    json, redisProperties.buildStreamKey(TOPIC), "1754000000000-2", topic -> {
                        redisLegacyCalls.incrementAndGet();
                        return PlainOrder.class;
                    })).isInstanceOf(RuntimeException.class);
            assertThat(kafkaLegacyCalls).hasValue(0);
            assertThat(redisLegacyCalls).hasValue(0);
        }
    }

    @Test
    void canonicalUpgradeProducesEquivalentLatestDomainPayloadWithoutLegacyFallback() {
        EventUpgraderFactory upgraders = new EventUpgraderFactory(List.of(new EventUpgrader() {
            @Override public String eventType() { return CANONICAL_TYPE; }
            @Override public int fromVersion() { return 1; }
            @Override public String upgrade(String json) {
                var object = JsonParser.parseString(json).getAsJsonObject();
                object.addProperty("currency", "CNY");
                return object.toString();
            }
        }));
        EventTypeRegistry kafkaRegistry = new DefaultEventTypeRegistry(List.of(), upgraders);
        kafkaRegistry.register(CANONICAL_TYPE, 1, CanonicalPureEvent.class);
        kafkaRegistry.register(CANONICAL_TYPE, 2, CanonicalPureEventV2.class);
        EventTypeRegistry redisRegistry = new DefaultEventTypeRegistry(List.of(), upgraders);
        redisRegistry.register(CANONICAL_TYPE, 1, CanonicalPureEvent.class);
        redisRegistry.register(CANONICAL_TYPE, 2, CanonicalPureEventV2.class);
        EventJsonCodec kafkaCodec = new com.orion.eventbus.kafka.codec.GsonEventJsonCodec(null, kafkaRegistry);
        EventJsonCodec redisCodec = new com.orion.eventbus.redis.codec.GsonEventJsonCodec(null, redisRegistry);
        KafkaEventBusProperties kafkaProperties = new KafkaEventBusProperties();
        kafkaProperties.setTopicPrefix("orion.");
        KafkaReceivedEventDeserializer kafka = new KafkaReceivedEventDeserializer(
                kafkaCodec, kafkaProperties,
                new KafkaIntegrationEventDeserializer(kafkaCodec, "orion."));
        RedisStreamProperties redisProperties = new RedisStreamProperties();
        RedisReceivedEventDeserializer redis = new RedisReceivedEventDeserializer(
                redisCodec, redisProperties, new IntegrationEventDeserializer(redisCodec));

        ReceivedEventEnvelope<?> kafkaData = kafka.deserialize(
                new ConsumerRecord<>("orion." + TOPIC, 3, 17L, "order-1", canonicalEnvelope()),
                topic -> { throw new AssertionError("canonical Kafka must not use legacy resolver"); });
        ReceivedEventEnvelope<?> redisData = redis.deserialize(
                canonicalEnvelope(), redisProperties.buildStreamKey(TOPIC), "1754000000000-2",
                topic -> { throw new AssertionError("canonical Redis must not use legacy resolver"); });

        assertThat(kafkaData.payload()).isInstanceOf(CanonicalPureEventV2.class);
        assertThat(redisData.payload()).isInstanceOf(CanonicalPureEventV2.class);
        assertThat(((CanonicalPureEventV2) kafkaData.payload()).currency).isEqualTo("CNY");
        assertThat(((CanonicalPureEventV2) redisData.payload()).currency).isEqualTo("CNY");
    }

    @Test
    void versionedKafkaHeadersAndRedisEnvelopeUpgradeToEquivalentPayloads() {
        EventUpgraderFactory upgraders = new EventUpgraderFactory(List.of(currencyUpgrader()));
        EventTypeRegistry kafkaRegistry = registry(upgraders);
        EventTypeRegistry redisRegistry = registry(upgraders);
        KafkaIntegrationEventDeserializer kafka = new KafkaIntegrationEventDeserializer(
                new com.orion.eventbus.kafka.codec.GsonEventJsonCodec(null, kafkaRegistry));
        IntegrationEventDeserializer redis = new IntegrationEventDeserializer(
                new com.orion.eventbus.redis.codec.GsonEventJsonCodec(null, redisRegistry));

        ConsumerRecord<String, String> kafkaRecord = record(envelope(PAYLOAD));
        kafkaRecord.headers().add("eventType", EVENT_TYPE.getBytes(StandardCharsets.UTF_8));
        kafkaRecord.headers().add("schemaVersion", "1".getBytes(StandardCharsets.UTF_8));
        String redisEnvelope = "{\"eventId\":\"event-1\",\"eventType\":\"" + EVENT_TYPE
                + "\",\"schemaVersion\":1,\"payload\":" + PAYLOAD + "}";

        KafkaReceivedIntegrationEventData kafkaData = kafka.deserialize(kafkaRecord, topic -> OrderV1.class);
        ReceivedIntegrationEventData redisData = redis.deserialize(redisEnvelope, topic -> OrderV1.class);

        assertThat(kafkaData.getPayload()).isInstanceOf(OrderV2.class);
        assertThat(redisData.getPayload()).isInstanceOf(OrderV2.class);
        assertThat(((OrderV2) kafkaData.getPayload()).orderId)
                .isEqualTo(((OrderV2) redisData.getPayload()).orderId);
        assertThat(((OrderV2) kafkaData.getPayload()).currency)
                .isEqualTo(((OrderV2) redisData.getPayload()).currency)
                .isEqualTo("CNY");
    }

    @Test
    void legacyKafkaRecordAndRedisEnvelopeDecodeToEquivalentPayloads() {
        KafkaIntegrationEventDeserializer kafka = new KafkaIntegrationEventDeserializer(
                new com.orion.eventbus.kafka.codec.GsonEventJsonCodec());
        IntegrationEventDeserializer redis = new IntegrationEventDeserializer(
                new com.orion.eventbus.redis.codec.GsonEventJsonCodec());

        KafkaReceivedIntegrationEventData kafkaData =
                kafka.deserialize(record(envelope(PAYLOAD)), topic -> PlainOrder.class);
        ReceivedIntegrationEventData redisData =
                redis.deserialize(envelope(PAYLOAD), topic -> PlainOrder.class);

        assertThat(kafkaData.getPayload()).isInstanceOf(PlainOrder.class);
        assertThat(redisData.getPayload()).isInstanceOf(PlainOrder.class);
        assertThat(((PlainOrder) kafkaData.getPayload()).orderId)
                .isEqualTo(((PlainOrder) redisData.getPayload()).orderId)
                .isEqualTo("order-1");
    }

    /** U4：legacy resolver 的 API 契约类型不再被 adapter 的实现基类依赖拒绝。 */
    @Test
    void apiContractResolverTypeDecodesOnBothAdaptersWithoutImplementationBase() {
        RecordingCodec kafkaCodec = new RecordingCodec();
        RecordingCodec redisCodec = new RecordingCodec();
        KafkaIntegrationEventDeserializer kafka = new KafkaIntegrationEventDeserializer(kafkaCodec);
        IntegrationEventDeserializer redis = new IntegrationEventDeserializer(redisCodec);

        KafkaReceivedIntegrationEventData kafkaData =
                kafka.deserialize(record(envelope(PAYLOAD)), topic -> ApiOnlyEvent.class);
        ReceivedIntegrationEventData redisData =
                redis.deserialize(envelope(PAYLOAD), topic -> ApiOnlyEvent.class);

        assertThat(kafkaData.getPayload()).isInstanceOf(ApiOnlyEvent.class);
        assertThat(redisData.getPayload()).isInstanceOf(ApiOnlyEvent.class);
        assertThat(kafkaCodec.decodeCalls).isEqualTo(1);
        assertThat(redisCodec.decodeCalls).isEqualTo(1);
    }

    private static EventTypeRegistry registry(EventUpgraderFactory upgraders) {
        EventTypeRegistry registry = new DefaultEventTypeRegistry(List.of(), upgraders);
        registry.register(EVENT_TYPE, 1, OrderV1.class);
        registry.register(EVENT_TYPE, 2, OrderV2.class);
        return registry;
    }

    private static EventUpgrader currencyUpgrader() {
        return new EventUpgrader() {
            @Override public String eventType() { return EVENT_TYPE; }
            @Override public int fromVersion() { return 1; }
            @Override public String upgrade(String json) {
                var object = JsonParser.parseString(json).getAsJsonObject();
                object.addProperty("currency", "CNY");
                return object.toString();
            }
        };
    }

    private static ConsumerRecord<String, String> record(String envelope) {
        return new ConsumerRecord<>(TOPIC, 0, 0L, "key", envelope);
    }

    private static String envelope(String payload) {
        return "{\"eventId\":\"event-1\",\"payload\":" + payload + "}";
    }

    private static String canonicalEnvelope() {
        return "{\"eventId\":\"event-canonical\","
                + "\"timestamp\":\"2026-08-01T01:02:03Z\","
                + "\"eventType\":\"" + CANONICAL_TYPE + "\",\"schemaVersion\":1,"
                + "\"topic\":\"" + TOPIC + "\",\"partitionKey\":\"order-1\","
                + "\"originConsumerId\":\"origin-A\","
                + "\"payload\":{\"id\":\"event-canonical\","
                + "\"raisedAt\":\"2026-08-01T01:00:00Z\"}}";
    }

    static class OrderV1 extends IntegrationEvent {
        String orderId;
    }

    static class OrderV2 extends IntegrationEvent {
        String orderId;
        String currency;
    }

    static class PlainOrder extends IntegrationEvent {
        String orderId;
    }

    public static class CanonicalPureEvent implements com.orion.api.event.DomainEvent {
        private String id;
        private Instant raisedAt;

        public CanonicalPureEvent() {
        }

        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return raisedAt; }
    }

    public static class CanonicalPureEventV2 extends CanonicalPureEvent {
        private String currency;
    }

    /** 仅实现 API 契约、不继承实现基类的事件。 */
    static final class ApiOnlyEvent implements com.orion.api.event.IntegrationEvent {
        @Override public String getTopic() { return TOPIC; }
        @Override public String getId() { return "api-only"; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    /** 记录 legacy decode 调用次数。 */
    static final class RecordingCodec implements EventJsonCodec {
        int decodeCalls;

        @Override public String encode(Object event) { throw new UnsupportedOperationException(); }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T decode(String json, Class<T> type) {
            decodeCalls++;
            return (T) new ApiOnlyEvent();
        }

        @Override
        public Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object decodeToLatest(String json, String eventType, int fromVersion) {
            throw new UnsupportedOperationException();
        }
    }
}
