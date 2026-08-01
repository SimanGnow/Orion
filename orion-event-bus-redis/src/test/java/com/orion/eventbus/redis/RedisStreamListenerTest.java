package com.orion.eventbus.redis;

import com.orion.api.event.DomainEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.redis.codec.IntegrationEventDeserializer;
import com.orion.eventbus.redis.codec.RedisReceivedEventDeserializer;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.stream.ObjectRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisStreamListenerTest {

    private static final String TOPIC = "orders.created";
    private static final String STREAM = "event:stream:" + TOPIC;
    private static final RecordId RECORD_ID = RecordId.of("1754000000000-7");
    private static final String JSON = "{\"eventId\":\"event-1\","
            + "\"timestamp\":\"2026-08-01T01:02:03Z\","
            + "\"eventType\":\"order.created.v1\",\"schemaVersion\":1,"
            + "\"topic\":\"" + TOPIC + "\",\"partitionKey\":\"order-1\","
            + "\"originConsumerId\":null,\"payload\":{\"id\":\"event-1\"}}";

    @Test
    void acknowledgesOnlyAfterNeutralConsumerSucceeds() {
        RedisFixture fixture = fixture(new PureEvent("event-1"));
        AtomicReference<ReceivedEventEnvelope<?>> consumed = new AtomicReference<>();
        RedisStreamListener listener = fixture.listener(envelope -> consumed.set(envelope));

        listener.onMessage(message());

        assertThat(consumed.get().payload()).isInstanceOf(PureEvent.class);
        verify(fixture.streamOperations)
                .acknowledge(STREAM, fixture.properties.getFullConsumerGroup(), RECORD_ID);
    }

    @Test
    void decodeFailureLeavesRecordPendingAndDoesNotInvokeConsumer() {
        RedisFixture fixture = fixture(new IllegalStateException("decode failed"));
        AtomicInteger consumeCalls = new AtomicInteger();

        fixture.listener(envelope -> consumeCalls.incrementAndGet()).onMessage(message());

        assertThat(consumeCalls).hasValue(0);
        verify(fixture.streamOperations, never())
                .acknowledge(STREAM, fixture.properties.getFullConsumerGroup(), RECORD_ID);
    }

    @Test
    void consumerFailureLeavesRecordPending() {
        RedisFixture fixture = fixture(new PureEvent("event-1"));

        fixture.listener(envelope -> {
            throw new IllegalStateException("handler failed");
        }).onMessage(message());

        verify(fixture.streamOperations, never())
                .acknowledge(STREAM, fixture.properties.getFullConsumerGroup(), RECORD_ID);
    }

    private static ObjectRecord<String, String> message() {
        return StreamRecords.objectBacked(JSON).withStreamKey(STREAM).withId(RECORD_ID);
    }

    private static RedisFixture fixture(Object decodedOrFailure) {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        StreamOperations<String, Object, Object> streamOperations = mock(StreamOperations.class);
        when(redisTemplate.opsForStream()).thenReturn(streamOperations);
        RedisStreamProperties properties = new RedisStreamProperties();
        EventJsonCodec codec = new FixedCodec(decodedOrFailure);
        RedisReceivedEventDeserializer deserializer = new RedisReceivedEventDeserializer(
                codec, properties, new IntegrationEventDeserializer(codec));
        return new RedisFixture(redisTemplate, streamOperations, properties, deserializer);
    }

    record PureEvent(String id) implements DomainEvent {
        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return Instant.parse("2026-08-01T01:00:00Z"); }
    }

    private record RedisFixture(
            StringRedisTemplate redisTemplate,
            StreamOperations<String, Object, Object> streamOperations,
            RedisStreamProperties properties,
            RedisReceivedEventDeserializer deserializer) {

        RedisStreamListener listener(com.orion.event.core.receive.ReceivedEventConsumer consumer) {
            return new RedisStreamListener(consumer, redisTemplate, properties, null, deserializer);
        }
    }

    private static final class FixedCodec implements EventJsonCodec {
        private final Object decodedOrFailure;

        private FixedCodec(Object decodedOrFailure) {
            this.decodedOrFailure = decodedOrFailure;
        }

        @Override public String encode(Object event) { throw new UnsupportedOperationException(); }
        @Override public <T> T decode(String json, Class<T> type) { throw new UnsupportedOperationException(); }
        @Override public Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object decodeToLatest(String json, String eventType, int fromVersion) {
            if (decodedOrFailure instanceof RuntimeException failure) {
                throw failure;
            }
            return decodedOrFailure;
        }
    }
}
