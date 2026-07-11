package com.orion.it.kafka;

import com.google.gson.JsonParser;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;
import com.orion.eventbus.kafka.codec.KafkaIntegrationEventDeserializer;
import com.orion.eventbus.kafka.codec.KafkaReceivedIntegrationEventData;
import com.orion.eventbus.redis.codec.IntegrationEventDeserializer;
import com.orion.eventbus.redis.codec.ReceivedIntegrationEventData;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaRedisDeserializerParityTest {

    private static final String EVENT_TYPE = "k3-order";
    private static final String TOPIC = "k3.orders";
    private static final String PAYLOAD =
            "{\"orderId\":\"order-1\",\"topic\":\"" + TOPIC + "\"}";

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
}
