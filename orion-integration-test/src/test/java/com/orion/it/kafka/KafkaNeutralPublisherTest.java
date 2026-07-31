package com.orion.it.kafka;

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
import com.orion.eventbus.kafka.KafkaEventBus;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KafkaNeutralPublisherTest {

    private static final Instant RAISED_AT = Instant.parse("2026-07-31T12:00:00Z");

    private RecordingKafkaTemplate kafkaTemplate;
    private RecordingCodec codec;
    private AtomicInteger resolverCalls;
    private KafkaEventBus eventBus;

    @BeforeEach
    void setUp() {
        kafkaTemplate = new RecordingKafkaTemplate();
        codec = new RecordingCodec();
        resolverCalls = new AtomicInteger();
        KafkaEventBusProperties properties = new KafkaEventBusProperties();
        properties.setTopicPrefix("kafka.test.");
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
                throw new AssertionError("neutral Kafka publisher must not resolve metadata again");
            }
        };
        eventBus = new KafkaEventBus(kafkaTemplate, properties, codec, failOnUseResolver);
    }

    @Test
    void exposesTheNeutralKafkaImplementationType() {
        assertThat(eventBus).isInstanceOf(EventBusImplementation.class);
        assertThat(((EventBusImplementation) eventBus).type()).isEqualTo("kafka");
    }

    @Test
    void sendsOneCanonicalRecordUsingOnlySnapshotValues() {
        OutboxDelivery delivery = delivery(Channel.DISTRIBUTED, "kafka", "snapshot.orders");

        eventBus.publish(delivery);

        assertThat(kafkaTemplate.calls).isOne();
        ProducerRecord<String, String> record = kafkaTemplate.record;
        assertThat(record.topic()).isEqualTo("kafka.test.snapshot.orders");
        assertThat(record.key()).isEqualTo("aggregate-1");
        assertThat(record.value()).isEqualTo("encoded-envelope");
        assertThat(record.headers()).isEmpty();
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
    void waitsForTheBrokerAcknowledgementBeforeReturning() throws Exception {
        kafkaTemplate.result = new CompletableFuture<>();

        CompletableFuture<Void> publish = CompletableFuture.runAsync(
                () -> eventBus.publish(delivery(Channel.DISTRIBUTED, "kafka", "snapshot.orders")));

        assertThat(kafkaTemplate.sendCalled.await(1, TimeUnit.SECONDS)).isTrue();
        assertThat(publish).isNotDone();
        kafkaTemplate.result.complete(null);
        publish.get(1, TimeUnit.SECONDS);
        assertThat(publish).isCompleted();
    }

    @Test
    void brokerAcknowledgementFailureEscapesSynchronously() {
        IllegalStateException sentinel = new IllegalStateException("broker ack failed");
        kafkaTemplate.result = CompletableFuture.failedFuture(sentinel);

        assertThatThrownBy(() -> eventBus.publish(
                delivery(Channel.DISTRIBUTED, "kafka", "snapshot.orders")))
                .isSameAs(sentinel);
    }

    @Test
    void interruptedAcknowledgementWaitRestoresTheInterruptFlag() throws Exception {
        kafkaTemplate.result = new CompletableFuture<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean interruptedAtExit = new AtomicBoolean();
        Thread publisher = new Thread(() -> {
            try {
                eventBus.publish(delivery(Channel.DISTRIBUTED, "kafka", "snapshot.orders"));
            } catch (Throwable throwable) {
                failure.set(throwable);
                interruptedAtExit.set(Thread.currentThread().isInterrupted());
            }
        });

        publisher.start();
        assertThat(kafkaTemplate.sendCalled.await(1, TimeUnit.SECONDS)).isTrue();
        publisher.interrupt();
        publisher.join(2_000);

        assertThat(publisher.isAlive()).isFalse();
        assertThat(failure.get())
                .isInstanceOf(IllegalStateException.class)
                .hasCauseInstanceOf(InterruptedException.class);
        assertThat(interruptedAtExit).isTrue();
    }

    @Test
    void targetMismatchFailsBeforeCodecOrKafkaIo() {
        assertThatThrownBy(() -> eventBus.publish(
                delivery(Channel.DISTRIBUTED, "redis", "snapshot.orders")))
                .isInstanceOf(TransportTargetMismatchException.class);

        assertZeroIo();
    }

    @Test
    void localDeliveryFailsBeforeCodecOrKafkaIo() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> eventBus.publish(delivery(Channel.LOCAL, null, null)))
                .withMessageContaining("DISTRIBUTED");

        assertZeroIo();
    }

    @Test
    void invalidSnapshotFailsBeforeCodecOrKafkaIo() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> eventBus.publish(delivery(Channel.DISTRIBUTED, "kafka", " ")))
                .withMessageContaining("topic");

        assertZeroIo();
    }

    private void assertZeroIo() {
        assertThat(codec.calls).isZero();
        assertThat(kafkaTemplate.calls).isZero();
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

    private static final class RecordingKafkaTemplate extends KafkaTemplate<String, String> {
        private int calls;
        private ProducerRecord<String, String> record;
        private CompletableFuture<SendResult<String, String>> result =
                CompletableFuture.completedFuture(null);
        private final CountDownLatch sendCalled = new CountDownLatch(1);

        private RecordingKafkaTemplate() {
            super(() -> {
                throw new AssertionError("recording KafkaTemplate must not create a producer");
            });
        }

        @Override
        public CompletableFuture<SendResult<String, String>> send(
                ProducerRecord<String, String> record) {
            calls++;
            this.record = record;
            sendCalled.countDown();
            return result;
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
