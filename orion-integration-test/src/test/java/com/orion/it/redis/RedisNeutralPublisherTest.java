package com.orion.it.redis;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.EventData;
import com.orion.event.bus.EventBusImplementation;
import com.orion.event.bus.TransportTargetMismatchException;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.PublishedEventEnvelope;
import com.orion.event.core.integration.TopicResolver;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.eventbus.redis.RedisEventBus;
import com.orion.eventbus.redis.RedisStreamService;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.connection.stream.RecordId;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisNeutralPublisherTest {

    private static final Instant RAISED_AT = Instant.parse("2026-07-31T12:00:00Z");

    private RecordingRedisStreamService streamService;
    private RecordingCodec codec;
    private AtomicInteger resolverCalls;
    private RedisEventBus eventBus;

    @BeforeEach
    void setUp() {
        streamService = new RecordingRedisStreamService();
        codec = new RecordingCodec();
        resolverCalls = new AtomicInteger();
        RedisStreamProperties properties = new RedisStreamProperties();
        properties.setStreamKeyPrefix("redis:test:");
        ObjectProvider<TopicResolver> failOnUseResolver = new ObjectProvider<>() {
            @Override
            public TopicResolver getObject(Object... args) {
                return unexpectedResolverUse();
            }

            @Override
            public TopicResolver getObject() {
                return unexpectedResolverUse();
            }

            @Override
            public TopicResolver getIfAvailable() {
                return unexpectedResolverUse();
            }

            @Override
            public TopicResolver getIfUnique() {
                return unexpectedResolverUse();
            }

            private TopicResolver unexpectedResolverUse() {
                resolverCalls.incrementAndGet();
                throw new AssertionError("neutral Redis publisher must not resolve metadata again");
            }
        };
        eventBus = new RedisEventBus(streamService, properties, codec, failOnUseResolver);
    }

    @Test
    void exposesTheNeutralRedisImplementationType() {
        assertThat(eventBus).isInstanceOf(EventBusImplementation.class);
        assertThat(((EventBusImplementation) eventBus).type()).isEqualTo("redis");
    }

    @Test
    void publishesTheCanonicalEnvelopeToTheSnapshottedStream() {
        OutboxDelivery delivery = delivery(Channel.DISTRIBUTED, "redis", "snapshot.orders");

        eventBus.publish(delivery);

        assertThat(streamService.calls).isOne();
        assertThat(streamService.streamKey).isEqualTo("redis:test:snapshot.orders");
        assertThat(streamService.message).isEqualTo("encoded-envelope");
        assertThat(codec.calls).isOne();
        assertThat(codec.encoded).isInstanceOfSatisfying(PublishedEventEnvelope.class, envelope -> {
            assertThat(envelope.eventId()).isEqualTo("event-1");
            assertThat(envelope.timestamp()).isEqualTo(RAISED_AT);
            assertThat(envelope.eventType()).isEqualTo("snapshot.orders.published");
            assertThat(envelope.schemaVersion()).isEqualTo(7);
            assertThat(envelope.topic()).isEqualTo("snapshot.orders");
            assertThat(envelope.partitionKey()).isEqualTo("aggregate-1");
            assertThat(envelope.originConsumerId()).isEqualTo("consumer-origin");
            assertThat(envelope.payload()).isSameAs(delivery.eventData().getPayload());
        });
        assertThat(resolverCalls).hasValue(0);
    }

    @Test
    void snapshotWinsOverPayloadAnnotationsAndResolverState() {
        eventBus.publish(delivery(Channel.DISTRIBUTED, "redis", "snapshot.wins"));

        assertThat(streamService.streamKey).isEqualTo("redis:test:snapshot.wins");
        PublishedEventEnvelope<?> envelope = (PublishedEventEnvelope<?>) codec.encoded;
        assertThat(envelope.topic()).isEqualTo("snapshot.wins");
        assertThat(envelope.eventType()).isEqualTo("snapshot.orders.published");
        assertThat(envelope.topic()).isNotEqualTo("annotation.orders");
        assertThat(envelope.eventType()).isNotEqualTo("annotation.orders.published");
        assertThat(resolverCalls).hasValue(0);
    }

    @Test
    void targetMismatchFailsBeforeCodecOrRedisIo() {
        assertThatThrownBy(() -> eventBus.publish(
                delivery(Channel.DISTRIBUTED, "kafka", "snapshot.orders")))
                .isInstanceOf(TransportTargetMismatchException.class);

        assertZeroIo();
    }

    @Test
    void localDeliveryFailsBeforeCodecOrRedisIo() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> eventBus.publish(delivery(Channel.LOCAL, null, null)))
                .withMessageContaining("DISTRIBUTED");

        assertZeroIo();
    }

    @Test
    void invalidSnapshotFailsBeforeCodecOrRedisIo() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> eventBus.publish(delivery(Channel.DISTRIBUTED, "redis", " ")))
                .withMessageContaining("topic");

        assertZeroIo();
    }

    private void assertZeroIo() {
        assertThat(codec.calls).isZero();
        assertThat(streamService.calls).isZero();
        assertThat(resolverCalls).hasValue(0);
    }

    private static OutboxDelivery delivery(Channel channel, String target, String topic) {
        AnnotatedTestEvent payload = new AnnotatedTestEvent(
                "event-1", "aggregate-1", RAISED_AT);
        return new OutboxDelivery(
                new TestEventData(payload.getId(), payload, payload.getRaisedAt()),
                channel,
                target,
                topic,
                payload.getArId(),
                "snapshot.orders.published",
                7,
                "consumer-origin");
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "annotation.orders")
    @RegisteredEvent(type = "annotation.orders.published", version = 99)
    private record AnnotatedTestEvent(String id, String arId, Instant raisedAt) implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public String getArId() {
            return arId;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }

        @Override
        public Long getVersion() {
            return 1L;
        }
    }

    private record TestEventData(String eventId, DomainEvent payload, Instant timestamp)
            implements EventData<DomainEvent> {
        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public DomainEvent getPayload() {
            return payload;
        }

        @Override
        public Instant getTimestamp() {
            return timestamp;
        }
    }

    private static final class RecordingRedisStreamService extends RedisStreamService {
        private int calls;
        private String streamKey;
        private String message;

        private RecordingRedisStreamService() {
            super(null);
        }

        @Override
        public RecordId sendMessage(String streamKey, String message) {
            calls++;
            this.streamKey = streamKey;
            this.message = message;
            return null;
        }
    }

    private static final class RecordingCodec implements EventJsonCodec {
        private int calls;
        private Object encoded;

        @Override
        public String encode(Object event) {
            calls++;
            encoded = event;
            return "encoded-envelope";
        }

        @Override
        public <T> T decode(String json, Class<T> type) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion) {
            throw new UnsupportedOperationException();
        }
    }
}
