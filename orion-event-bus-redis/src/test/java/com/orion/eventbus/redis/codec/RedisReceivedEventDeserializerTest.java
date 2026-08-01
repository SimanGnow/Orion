package com.orion.eventbus.redis.codec;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.IntegrationEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisReceivedEventDeserializerTest {

    private static final String TOPIC = "orders.created";
    private static final String STREAM_KEY = "event:stream:" + TOPIC;
    private static final String RECORD_ID = "1754000000000-7";

    @Test
    void canonicalMarkerDecodesPureDomainEventAndPreservesAuthoritativeMetadata() {
        PureDomainEvent decoded = new PureDomainEvent("event-1", "aggregate-decoded");
        CapturingCodec codec = new CapturingCodec(decoded, null);
        AtomicInteger legacyCalls = new AtomicInteger();

        ReceivedEventEnvelope<?> envelope = deserializer(codec).deserialize(
                canonicalJson("event-1", TOPIC), STREAM_KEY, RECORD_ID, countingResolver(legacyCalls));

        assertThat(envelope.eventId()).isEqualTo("event-1");
        assertThat(envelope.timestamp()).isEqualTo(Instant.parse("2026-08-01T01:02:03Z"));
        assertThat(envelope.eventType()).isEqualTo("order.created.v1");
        assertThat(envelope.schemaVersion()).isEqualTo(3);
        assertThat(envelope.topic()).isEqualTo(TOPIC);
        assertThat(envelope.partitionKey()).isEqualTo("aggregate-wire");
        assertThat(envelope.originConsumerId()).isEqualTo("billing-projection");
        assertThat(envelope.payload()).isSameAs(decoded);
        assertThat(envelope.brokerPosition()).isEqualTo(BrokerPosition.redis(STREAM_KEY, RECORD_ID));
        assertThat(codec.latestEventType).isEqualTo("order.created.v1");
        assertThat(codec.latestVersion).isEqualTo(3);
        assertThat(codec.latestJson).contains("\"id\":\"payload-claim-is-not-authoritative\"");
        assertThat(legacyCalls).hasValue(0);
    }

    @Test
    void canonicalMarkerRequiresEveryStrictMetadataFieldWithoutCallingLegacyResolver() {
        String[] invalid = {
                canonicalJson("event-1", TOPIC).replace("\"eventId\":\"event-1\",", ""),
                canonicalJson("event-1", TOPIC).replace("\"eventType\":\"order.created.v1\",", ""),
                canonicalJson("event-1", TOPIC).replace("\"schemaVersion\":3,", ""),
                canonicalJson("event-1", TOPIC).replace("\"topic\":\"orders.created\",", ""),
                canonicalJson("event-1", TOPIC).replace("\"timestamp\":\"2026-08-01T01:02:03Z\",", ""),
                canonicalJson("event-1", TOPIC).replace("\"payload\":{\"id\":\"payload-claim-is-not-authoritative\"}", "\"payload\":null"),
                canonicalJson("event-1", TOPIC).replace("\"schemaVersion\":3", "\"schemaVersion\":0"),
                canonicalJson("event-1", TOPIC).replace("\"partitionKey\":\"aggregate-wire\"", "\"partitionKey\":null"),
                canonicalJson("event-1", TOPIC).replace("2026-08-01T01:02:03Z", "not-an-instant")
        };

        for (String json : invalid) {
            AtomicInteger legacyCalls = new AtomicInteger();
            assertThatThrownBy(() -> deserializer(new CapturingCodec(
                    new PureDomainEvent("event-1", "aggregate-decoded"), null))
                    .deserialize(json, STREAM_KEY, RECORD_ID, countingResolver(legacyCalls)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(legacyCalls).hasValue(0);
        }
    }

    @Test
    void canonicalUpgradeFailureNeverFallsBackToLegacyResolver() {
        AtomicInteger legacyCalls = new AtomicInteger();
        IllegalStateException upgradeFailure = new IllegalStateException("missing upgrade hop");

        assertThatThrownBy(() -> deserializer(new CapturingCodec(null, upgradeFailure))
                .deserialize(canonicalJson("event-1", TOPIC), STREAM_KEY, RECORD_ID,
                        countingResolver(legacyCalls)))
                .isSameAs(upgradeFailure);
        assertThat(legacyCalls).hasValue(0);
    }

    @Test
    void canonicalRejectsNonDomainResultIdMismatchAndStreamTopicMismatch() {
        AtomicInteger legacyCalls = new AtomicInteger();

        assertThatThrownBy(() -> deserializer(new CapturingCodec("not-an-event", null))
                .deserialize(canonicalJson("event-1", TOPIC), STREAM_KEY, RECORD_ID,
                        countingResolver(legacyCalls)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("DomainEvent");

        assertThatThrownBy(() -> deserializer(new CapturingCodec(
                new PureDomainEvent("different-id", "aggregate-decoded"), null))
                .deserialize(canonicalJson("event-1", TOPIC), STREAM_KEY, RECORD_ID,
                        countingResolver(legacyCalls)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("eventId");

        assertThatThrownBy(() -> deserializer(new CapturingCodec(
                new PureDomainEvent("event-1", "aggregate-decoded"), null))
                .deserialize(canonicalJson("event-1", TOPIC), "event:stream:wrong", RECORD_ID,
                        countingResolver(legacyCalls)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("stream");

        assertThat(legacyCalls).hasValue(0);
    }

    @Test
    void missingCanonicalMarkerUsesFrozenLegacyNormalization() {
        LegacyEvent legacy = new LegacyEvent();
        CapturingCodec codec = new CapturingCodec(null, null);
        codec.legacyResult = legacy;
        AtomicInteger legacyCalls = new AtomicInteger();
        String json = "{\"eventId\":\"legacy-envelope-id\","
                + "\"timestamp\":\"2026-08-01T02:03:04Z\","
                + "\"payload\":{\"topic\":\"" + TOPIC + "\"}}";

        ReceivedEventEnvelope<?> envelope = deserializer(codec).deserialize(
                json, STREAM_KEY, RECORD_ID, topic -> {
                    legacyCalls.incrementAndGet();
                    return LegacyEvent.class;
                });

        assertThat(legacyCalls).hasValue(1);
        assertThat(envelope.eventId()).isEqualTo("legacy-envelope-id");
        assertThat(envelope.eventType()).isEqualTo(LegacyEvent.class.getName());
        assertThat(envelope.schemaVersion()).isEqualTo(1);
        assertThat(envelope.topic()).isEqualTo(TOPIC);
        assertThat(envelope.partitionKey()).isEqualTo(legacy.getId());
        assertThat(envelope.originConsumerId()).isNull();
        assertThat(envelope.payload()).isSameAs(legacy);
        assertThat(envelope.brokerPosition()).isEqualTo(BrokerPosition.redis(STREAM_KEY, RECORD_ID));
    }

    @Test
    void legacyRootTopicResolvesTypeWhenPayloadDoesNotCarryTopic() {
        LegacyEvent legacy = new LegacyEvent();
        CapturingCodec codec = new CapturingCodec(null, null);
        codec.legacyResult = legacy;
        AtomicInteger resolverCalls = new AtomicInteger();
        String json = "{\"eventId\":\"legacy-envelope-id\","
                + "\"timestamp\":\"2026-08-01T02:03:04Z\","
                + "\"topic\":\"" + TOPIC + "\",\"payload\":{}}";

        ReceivedEventEnvelope<?> envelope = deserializer(codec).deserialize(
                json, STREAM_KEY, RECORD_ID, topic -> {
                    resolverCalls.incrementAndGet();
                    assertThat(topic).isEqualTo(TOPIC);
                    return LegacyEvent.class;
                });

        assertThat(resolverCalls).hasValue(1);
        assertThat(envelope.topic()).isEqualTo(TOPIC);
        assertThat(envelope.payload()).isSameAs(legacy);
    }

    @Test
    void legacyRootMetadataOverridesPayloadWhileOriginStaysNullAndAggregateIdWinsPartitionFallback() {
        LegacyAggregateEvent legacy = new LegacyAggregateEvent();
        CapturingCodec codec = new CapturingCodec(legacy, null);
        String json = "{\"eventId\":\"legacy-envelope-id\","
                + "\"timestamp\":\"2026-08-01T02:03:04Z\","
                + "\"eventType\":\"legacy.root.type\",\"schemaVersion\":2,"
                + "\"topic\":\"" + TOPIC + "\",\"originConsumerId\":\"origin-legacy\","
                + "\"payload\":{\"topic\":\"payload.topic\"}}";

        ReceivedEventEnvelope<?> envelope = deserializer(codec).deserialize(
                json, STREAM_KEY, RECORD_ID, topic -> {
                    throw new AssertionError("versioned legacy decode must not use topic resolver");
                });

        assertThat(envelope.eventType()).isEqualTo("legacy.root.type");
        assertThat(envelope.schemaVersion()).isEqualTo(2);
        assertThat(envelope.topic()).isEqualTo(TOPIC);
        assertThat(envelope.partitionKey()).isEqualTo("aggregate-legacy");
        assertThat(envelope.originConsumerId()).isNull();
    }

    private static RedisReceivedEventDeserializer deserializer(CapturingCodec codec) {
        RedisStreamProperties properties = new RedisStreamProperties();
        return new RedisReceivedEventDeserializer(
                codec, properties, new IntegrationEventDeserializer(codec));
    }

    private static IntegrationEventTypeResolver countingResolver(AtomicInteger calls) {
        return topic -> {
            calls.incrementAndGet();
            return LegacyEvent.class;
        };
    }

    private static String canonicalJson(String eventId, String topic) {
        return "{\"eventId\":\"" + eventId + "\","
                + "\"timestamp\":\"2026-08-01T01:02:03Z\","
                + "\"eventType\":\"order.created.v1\","
                + "\"schemaVersion\":3,"
                + "\"topic\":\"" + topic + "\","
                + "\"partitionKey\":\"aggregate-wire\","
                + "\"originConsumerId\":\"billing-projection\","
                + "\"payload\":{\"id\":\"payload-claim-is-not-authoritative\"}}";
    }

    record PureDomainEvent(String id, String arId) implements DomainEvent {
        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return Instant.parse("2026-08-01T01:00:00Z"); }
        @Override public String getArId() { return arId; }
    }

    static class LegacyEvent implements IntegrationEvent {
        @Override public String getTopic() { return TOPIC; }
        @Override public String getId() { return "legacy-event"; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    static final class LegacyAggregateEvent extends LegacyEvent {
        @Override public String getArId() { return "aggregate-legacy"; }
    }

    static final class CapturingCodec implements EventJsonCodec {
        private final Object latestResult;
        private final RuntimeException latestFailure;
        private Object legacyResult;
        private String latestJson;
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
            latestJson = json;
            latestEventType = eventType;
            latestVersion = fromVersion;
            if (latestFailure != null) {
                throw latestFailure;
            }
            return latestResult;
        }
    }
}
