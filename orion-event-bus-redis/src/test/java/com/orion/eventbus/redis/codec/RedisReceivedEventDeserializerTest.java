package com.orion.eventbus.redis.codec;

import com.orion.api.event.DomainEvent;
import com.orion.event.codec.gson.GsonEventJsonCodec;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisReceivedEventDeserializerTest {

    private static final String TYPE = "u7.redis.event";
    private static final String BODY = "{\"eventId\":\"e1\",\"timestamp\":\"2026-01-02T03:04:05Z\","
            + "\"eventType\":\"" + TYPE + "\",\"schemaVersion\":1,\"topic\":\"orders\","
            + "\"partitionKey\":\"aggregate-1\",\"originConsumerId\":null,"
            + "\"payload\":{\"id\":\"e1\",\"raisedAt\":\"2026-01-02T03:04:05Z\"}}";

    @Test
    void derivesCanonicalRedisPositionAndTypedPayload() {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();
        registry.register(TYPE, 1, RedisEvent.class);
        RedisReceivedEventDeserializer deserializer = new RedisReceivedEventDeserializer(
                new GsonEventJsonCodec(null, registry), properties());

        ReceivedEventEnvelope<? extends DomainEvent> envelope = deserializer.deserialize(
                BODY, "event:stream:orders", "1710000000000-0");

        assertThat(envelope.eventId()).isEqualTo("e1");
        assertThat(envelope.payload()).isInstanceOf(RedisEvent.class);
        assertThat(envelope.brokerPosition()).isEqualTo(new BrokerPosition(
                "redis:event:stream:orders", "1710000000000-0",
                BrokerPosition.Kind.REDIS_RECORD_ID));
    }

    @Test
    void brokerMismatchStopsBeforeTypedDecode() {
        AtomicInteger calls = new AtomicInteger();
        RedisReceivedEventDeserializer deserializer = new RedisReceivedEventDeserializer(
                failingCodec(calls), properties());

        assertThatThrownBy(() -> deserializer.deserialize(BODY, "event:stream:other", "1-0"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Redis stream key does not match canonical topic");
        assertThat(calls).hasValue(0);
    }

    @Test
    void payloadShapeFailurePrecedesBrokerMismatch() {
        AtomicInteger calls = new AtomicInteger();
        RedisReceivedEventDeserializer deserializer = new RedisReceivedEventDeserializer(
                failingCodec(calls), properties());

        assertThatThrownBy(() -> deserializer.deserialize(
                BODY.replace("{\"id\":\"e1\",\"raisedAt\":\"2026-01-02T03:04:05Z\"}", "[]"),
                "event:stream:other", "1-0"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("payload must be a JSON object");
        assertThat(calls).hasValue(0);
    }

    private static RedisStreamProperties properties() {
        RedisStreamProperties properties = new RedisStreamProperties();
        properties.setStreamKeyPrefix("event:stream:");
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

    public static final class RedisEvent implements DomainEvent {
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
