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

import static org.assertj.core.api.Assertions.assertThat;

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

    /**
     * 2.1-K6 D5（README #11）：resolver 返回仅实现 api 契约、未继承 core {@link IntegrationEvent} 的类时，
     * Kafka/Redis 两侧均应 isAssignableFrom 预校验 -> 准确 warn + null payload（跳过 decode），**无 unchecked CCE 误标**。
     *
     * <p>RED：Redis 侧当前 legacy 路径 unchecked cast 后直接 decode -> decode 被调用（CCE 被 catch 误标「反序列化失败」）。
     * GREEN：Redis 侧对齐 Kafka {@code decodeLegacy}（isAssignableFrom + asSubclass）-> 跳过 decode。
     */
    @Test
    void illegalResolverTypeBothSidesSkipDecodeWithoutCceMislabel() {
        RecordingCodec kafkaCodec = new RecordingCodec();
        RecordingCodec redisCodec = new RecordingCodec();
        KafkaIntegrationEventDeserializer kafka = new KafkaIntegrationEventDeserializer(kafkaCodec);
        IntegrationEventDeserializer redis = new IntegrationEventDeserializer(redisCodec);

        KafkaReceivedIntegrationEventData kafkaData =
                kafka.deserialize(record(envelope(PAYLOAD)), topic -> ApiOnlyEvent.class);
        ReceivedIntegrationEventData redisData =
                redis.deserialize(envelope(PAYLOAD), topic -> ApiOnlyEvent.class);

        assertThat(kafkaData.getPayload()).isNull();
        assertThat(redisData.getPayload()).isNull();
        assertThat(kafkaCodec.decodeCalls)
                .as("Kafka skips decode for non-core class (isAssignableFrom precheck)").isZero();
        assertThat(redisCodec.decodeCalls)
                .as("Redis skips decode for non-core class (no unchecked CCE mislabel)").isZero();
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

    /** 仅实现 api 契约、不继承 core {@link IntegrationEvent} 的事件--自定义 resolver 可合法返回此类（镜像 Kafka 侧 fixture）。 */
    static final class ApiOnlyEvent implements com.orion.api.event.IntegrationEvent {
        @Override public String getTopic() { return TOPIC; }
        @Override public String getId() { return "api-only"; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    /** 记录 decode 调用次数（断言「跳过 decode」的 isAssignableFrom 预校验）。 */
    static final class RecordingCodec implements EventJsonCodec {
        int decodeCalls;

        @Override public String encode(Object event) { throw new UnsupportedOperationException(); }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T decode(String json, Class<T> type) {
            decodeCalls++;
            return null;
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
