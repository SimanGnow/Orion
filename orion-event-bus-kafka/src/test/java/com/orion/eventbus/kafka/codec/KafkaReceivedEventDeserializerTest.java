package com.orion.eventbus.kafka.codec;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.IntegrationEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KafkaReceivedEventDeserializerTest {

    private static final String TOPIC = "orders.created";
    private static final String PHYSICAL_TOPIC = "orion." + TOPIC;

    @Test
    void headerlessCanonicalRecordDecodesPureDomainEventAndUsesBodyMetadata() {
        PureDomainEvent decoded = new PureDomainEvent("event-1", "decoded-ar");
        CapturingCodec codec = new CapturingCodec(decoded, null);
        AtomicInteger legacyCalls = new AtomicInteger();

        ReceivedEventEnvelope<?> envelope = deserializer(codec).deserialize(
                canonicalRecord(canonicalJson("event-1", TOPIC), PHYSICAL_TOPIC, "aggregate-wire"),
                countingResolver(legacyCalls));

        assertThat(envelope.eventId()).isEqualTo("event-1");
        assertThat(envelope.timestamp()).isEqualTo(Instant.parse("2026-08-01T01:02:03Z"));
        assertThat(envelope.eventType()).isEqualTo("order.created.v1");
        assertThat(envelope.schemaVersion()).isEqualTo(3);
        assertThat(envelope.topic()).isEqualTo(TOPIC);
        assertThat(envelope.partitionKey()).isEqualTo("aggregate-wire");
        assertThat(envelope.originConsumerId()).isEqualTo("billing-projection");
        assertThat(envelope.payload()).isSameAs(decoded);
        assertThat(envelope.brokerPosition()).isEqualTo(BrokerPosition.kafka(PHYSICAL_TOPIC, 2, 42L));
        assertThat(codec.latestEventType).isEqualTo("order.created.v1");
        assertThat(codec.latestVersion).isEqualTo(3);
        assertThat(legacyCalls).hasValue(0);
    }

    @Test
    void canonicalMarkerRequiresStrictBodyMetadataAndNeverCallsLegacyResolver() {
        String[] invalid = {
                canonicalJson("event-1", TOPIC).replace("\"eventId\":\"event-1\",", ""),
                canonicalJson("event-1", TOPIC).replace("\"eventType\":\"order.created.v1\",", ""),
                canonicalJson("event-1", TOPIC).replace("\"schemaVersion\":3,", ""),
                canonicalJson("event-1", TOPIC).replace("\"topic\":\"orders.created\",", ""),
                canonicalJson("event-1", TOPIC).replace("\"timestamp\":\"2026-08-01T01:02:03Z\",", ""),
                canonicalJson("event-1", TOPIC).replace("\"payload\":{\"id\":\"ignored-wire-payload\"}", "\"payload\":null"),
                canonicalJson("event-1", TOPIC).replace("\"schemaVersion\":3", "\"schemaVersion\":0"),
                canonicalJson("event-1", TOPIC).replace("\"partitionKey\":\"aggregate-wire\"", "\"partitionKey\":null")
        };

        for (String json : invalid) {
            AtomicInteger legacyCalls = new AtomicInteger();
            assertThatThrownBy(() -> deserializer(new CapturingCodec(
                    new PureDomainEvent("event-1", "decoded-ar"), null))
                    .deserialize(canonicalRecord(json, PHYSICAL_TOPIC, "aggregate-wire"),
                            countingResolver(legacyCalls)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(legacyCalls).hasValue(0);
        }
    }

    @Test
    void canonicalFailuresDoNotFallBackAndBrokerMetadataCannotRedirectBody() {
        AtomicInteger legacyCalls = new AtomicInteger();
        IllegalStateException upgradeFailure = new IllegalStateException("upgrade failed");

        assertThatThrownBy(() -> deserializer(new CapturingCodec(null, upgradeFailure))
                .deserialize(canonicalRecord(canonicalJson("event-1", TOPIC), PHYSICAL_TOPIC, "aggregate-wire"),
                        countingResolver(legacyCalls)))
                .isSameAs(upgradeFailure);

        assertThatThrownBy(() -> deserializer(new CapturingCodec("not-domain", null))
                .deserialize(canonicalRecord(canonicalJson("event-1", TOPIC), PHYSICAL_TOPIC, "aggregate-wire"),
                        countingResolver(legacyCalls)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DomainEvent");

        assertThatThrownBy(() -> deserializer(new CapturingCodec(
                new PureDomainEvent("different-id", "decoded-ar"), null))
                .deserialize(canonicalRecord(canonicalJson("event-1", TOPIC), PHYSICAL_TOPIC, "aggregate-wire"),
                        countingResolver(legacyCalls)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("eventId");

        assertThatThrownBy(() -> deserializer(new CapturingCodec(
                new PureDomainEvent("event-1", "decoded-ar"), null))
                .deserialize(canonicalRecord(canonicalJson("event-1", TOPIC), "orion.wrong", "aggregate-wire"),
                        countingResolver(legacyCalls)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("topic");

        assertThatThrownBy(() -> deserializer(new CapturingCodec(
                new PureDomainEvent("event-1", "decoded-ar"), null))
                .deserialize(canonicalRecord(canonicalJson("event-1", TOPIC), PHYSICAL_TOPIC, "wrong-key"),
                        countingResolver(legacyCalls)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("partitionKey");

        assertThat(legacyCalls).hasValue(0);
    }

    @Test
    void markerAbsentVersionHeadersRemainLegacyDecodeOnly() {
        LegacyEvent legacy = new LegacyEvent();
        CapturingCodec codec = new CapturingCodec(legacy, null);
        AtomicInteger legacyCalls = new AtomicInteger();
        ConsumerRecord<String, String> record = canonicalRecord(
                legacyJson("legacy-id"), PHYSICAL_TOPIC, "record-key");
        record.headers().add("eventType", "legacy.header.type".getBytes(StandardCharsets.UTF_8));
        record.headers().add("schemaVersion", "7".getBytes(StandardCharsets.UTF_8));

        ReceivedEventEnvelope<?> envelope = deserializer(codec).deserialize(
                record, countingResolver(legacyCalls));

        assertThat(codec.latestEventType).isEqualTo("legacy.header.type");
        assertThat(codec.latestVersion).isEqualTo(7);
        assertThat(legacyCalls).hasValue(0);
        assertThat(envelope.eventType()).isEqualTo(LegacyEvent.class.getName());
        assertThat(envelope.schemaVersion()).isEqualTo(1);
        assertThat(envelope.topic()).isEqualTo(TOPIC);
        assertThat(envelope.partitionKey()).isEqualTo("record-key");
        assertThat(envelope.originConsumerId()).isNull();
    }

    @Test
    void markerAbsentWithoutHeadersUsesLogicalTopicResolver() {
        LegacyEvent legacy = new LegacyEvent();
        CapturingCodec codec = new CapturingCodec(null, null);
        codec.legacyResult = legacy;
        AtomicInteger legacyCalls = new AtomicInteger();

        ReceivedEventEnvelope<?> envelope = deserializer(codec).deserialize(
                canonicalRecord(legacyJson("legacy-id"), PHYSICAL_TOPIC, null),
                topic -> {
                    assertThat(topic).isEqualTo(TOPIC);
                    legacyCalls.incrementAndGet();
                    return LegacyEvent.class;
                });

        assertThat(legacyCalls).hasValue(1);
        assertThat(envelope.partitionKey()).isEqualTo(legacy.getId());
        assertThat(envelope.brokerPosition()).isEqualTo(BrokerPosition.kafka(PHYSICAL_TOPIC, 2, 42L));
    }

    private static KafkaReceivedEventDeserializer deserializer(CapturingCodec codec) {
        KafkaEventBusProperties properties = new KafkaEventBusProperties();
        properties.setTopicPrefix("orion.");
        return new KafkaReceivedEventDeserializer(
                codec, properties, new KafkaIntegrationEventDeserializer(codec, "orion."));
    }

    private static IntegrationEventTypeResolver countingResolver(AtomicInteger calls) {
        return topic -> {
            calls.incrementAndGet();
            return LegacyEvent.class;
        };
    }

    private static ConsumerRecord<String, String> canonicalRecord(String json, String topic, String key) {
        return new ConsumerRecord<>(topic, 2, 42L, key, json);
    }

    private static String canonicalJson(String eventId, String topic) {
        return "{\"eventId\":\"" + eventId + "\","
                + "\"timestamp\":\"2026-08-01T01:02:03Z\","
                + "\"eventType\":\"order.created.v1\",\"schemaVersion\":3,"
                + "\"topic\":\"" + topic + "\",\"partitionKey\":\"aggregate-wire\","
                + "\"originConsumerId\":\"billing-projection\","
                + "\"payload\":{\"id\":\"ignored-wire-payload\"}}";
    }

    private static String legacyJson(String eventId) {
        return "{\"eventId\":\"" + eventId + "\","
                + "\"timestamp\":\"2026-08-01T01:02:03Z\","
                + "\"payload\":{\"topic\":\"" + TOPIC + "\"}}";
    }

    record PureDomainEvent(String id, String arId) implements DomainEvent {
        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return Instant.parse("2026-08-01T01:00:00Z"); }
        @Override public String getArId() { return arId; }
    }

    @com.orion.api.annotation.Subscribe(TOPIC)
    static final class LegacyEvent implements IntegrationEvent {
        @Override public String getTopic() { return TOPIC; }
        @Override public String getId() { return "legacy-event"; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    static final class CapturingCodec implements EventJsonCodec {
        private final Object latestResult;
        private final RuntimeException latestFailure;
        private Object legacyResult;
        private String latestEventType;
        private int latestVersion;

        CapturingCodec(Object latestResult, RuntimeException latestFailure) {
            this.latestResult = latestResult;
            this.latestFailure = latestFailure;
        }

        @Override public String encode(Object event) { throw new UnsupportedOperationException(); }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T decode(String json, Class<T> type) {
            return (T) legacyResult;
        }

        @Override
        public Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object decodeToLatest(String json, String eventType, int fromVersion) {
            latestEventType = eventType;
            latestVersion = fromVersion;
            if (latestFailure != null) {
                throw latestFailure;
            }
            return latestResult;
        }
    }
}
