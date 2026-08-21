package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.event.codec.gson.GsonEventJsonCodec;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;
import com.orion.eventbus.kafka.codec.KafkaReceivedEventDeserializer;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import com.orion.eventbus.redis.codec.RedisReceivedEventDeserializer;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CanonicalReceiveParityTest {

    private static final String TYPE = "u7.parity.event";
    private static final String TOPIC = "orders";
    private static final String PARTITION_KEY = "ar-1";
    private static final String STREAM_KEY = "event:stream:orders";
    private static final String KAFKA_TOPIC = "wire.orders";

    @Test
    void redisAndKafkaDecodeTheSameCanonicalEnvelopeAndDerivePositions() {
        EventTypeRegistry registry = registry(new EventUpgraderFactory());
        String body = body("2", "\"CNY\"", "\"consumer-a\"");
        RedisReceivedEventDeserializer redis = new RedisReceivedEventDeserializer(
                new GsonEventJsonCodec(null, registry), redisProperties());
        KafkaReceivedEventDeserializer kafka = new KafkaReceivedEventDeserializer(
                new GsonEventJsonCodec(null, registry), kafkaProperties());

        ReceivedEventEnvelope<? extends DomainEvent> redisEnvelope = redis.deserialize(body, STREAM_KEY, "1-0");
        ReceivedEventEnvelope<? extends DomainEvent> kafkaEnvelope = kafka.deserialize(
                new ConsumerRecord<>(KAFKA_TOPIC, 3, 42L, PARTITION_KEY, body));

        assertThat(redisEnvelope.eventId()).isEqualTo(kafkaEnvelope.eventId()).isEqualTo("e1");
        assertThat(redisEnvelope.eventType()).isEqualTo(kafkaEnvelope.eventType()).isEqualTo(TYPE);
        assertThat(redisEnvelope.schemaVersion()).isEqualTo(kafkaEnvelope.schemaVersion()).isEqualTo(2);
        assertThat(redisEnvelope.topic()).isEqualTo(kafkaEnvelope.topic()).isEqualTo(TOPIC);
        assertThat(redisEnvelope.partitionKey()).isEqualTo(kafkaEnvelope.partitionKey()).isEqualTo(PARTITION_KEY);
        assertThat(redisEnvelope.originConsumerId()).isEqualTo(kafkaEnvelope.originConsumerId())
                .isEqualTo("consumer-a");
        assertThat(redisEnvelope.payload().getId()).isEqualTo(kafkaEnvelope.payload().getId());
        assertThat(redisEnvelope.payload().getRaisedAt()).isEqualTo(kafkaEnvelope.payload().getRaisedAt());
        assertThat(((ParityEvent) redisEnvelope.payload()).currency)
                .isEqualTo(((ParityEvent) kafkaEnvelope.payload()).currency)
                .isEqualTo("CNY");
        assertThat(redisEnvelope.brokerPosition())
                .isEqualTo(new BrokerPosition("redis:event:stream:orders", "1-0",
                        BrokerPosition.Kind.REDIS_RECORD_ID));
        assertThat(kafkaEnvelope.brokerPosition())
                .isEqualTo(new BrokerPosition("kafka:wire.orders:3", "42",
                        BrokerPosition.Kind.KAFKA_OFFSET));
    }

    @Test
    void redisAndKafkaUpgradeV1PayloadsThroughTheSameRegistry() {
        EventUpgraderFactory upgraders = new EventUpgraderFactory(List.of(addCurrency()));
        EventTypeRegistry registry = registry(upgraders);
        String body = body("1", "null", "null");
        ReceivedEventEnvelope<? extends DomainEvent> redis = new RedisReceivedEventDeserializer(
                new GsonEventJsonCodec(null, registry), redisProperties()).deserialize(body, STREAM_KEY, "1-1");
        ReceivedEventEnvelope<? extends DomainEvent> kafka = new KafkaReceivedEventDeserializer(
                new GsonEventJsonCodec(null, registry), kafkaProperties()).deserialize(
                new ConsumerRecord<>(KAFKA_TOPIC, 0, 7L, PARTITION_KEY, body));

        assertThat(((ParityEvent) redis.payload()).currency).isEqualTo("CNY");
        assertThat(((ParityEvent) kafka.payload()).currency).isEqualTo("CNY");
    }

    @Test
    void brokerMismatchFailsBeforeTypedDecodeOnBothAdapters() {
        CountingCodec codec = new CountingCodec(new IllegalStateException("must not decode"));
        RedisReceivedEventDeserializer redis = new RedisReceivedEventDeserializer(codec, redisProperties());
        assertThatThrownBy(() -> redis.deserialize(body("2", "null", "null"), "wrong-stream", "1-0"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Redis stream key does not match canonical topic");
        assertThat(codec.calls).isZero();

        codec = new CountingCodec(new IllegalStateException("must not decode"));
        KafkaReceivedEventDeserializer kafka = new KafkaReceivedEventDeserializer(codec, kafkaProperties());
        assertThatThrownBy(() -> kafka.deserialize(new ConsumerRecord<>("wire.other", 0, 1L,
                PARTITION_KEY, body("2", "null", "null"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Kafka record does not match canonical topic/key");
        assertThat(codec.calls).isZero();
    }

    @Test
    void malformedSchemaHasSameMessageAndCauseAcrossAdapters() {
        String body = body("1.5", "null", "null");
        Throwable redis = catchThrowable(() -> new RedisReceivedEventDeserializer(
                new CountingCodec(null), redisProperties()).deserialize(body, STREAM_KEY, "1-0"));
        Throwable kafka = catchThrowable(() -> new KafkaReceivedEventDeserializer(
                new CountingCodec(null), kafkaProperties()).deserialize(
                new ConsumerRecord<>(KAFKA_TOPIC, 0, 1L, PARTITION_KEY, body)));

        assertThat(redis).isInstanceOf(IllegalArgumentException.class);
        assertThat(kafka).isInstanceOf(IllegalArgumentException.class);
        assertThat(redis).hasMessage("schemaVersion must be a positive 32-bit integer");
        assertThat(kafka).hasMessage(redis.getMessage());
        assertThat(redis.getCause()).isInstanceOf(ArithmeticException.class);
        assertThat(kafka.getCause()).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void typedCauseIsRetainedAndOriginIsValidatedAfterDecode() {
        IllegalStateException original = new IllegalStateException("codec failed");
        RedisReceivedEventDeserializer redis = new RedisReceivedEventDeserializer(
                new CountingCodec(original), redisProperties());
        assertThatThrownBy(() -> redis.deserialize(body("2", "null", "1"), STREAM_KEY, "1-0"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("canonical payload decode failed: eventType=" + TYPE + ", schemaVersion=2")
                .hasCause(original);

        KafkaReceivedEventDeserializer kafka = new KafkaReceivedEventDeserializer(
                new CountingCodec(null), kafkaProperties());
        assertThatThrownBy(() -> kafka.deserialize(new ConsumerRecord<>(KAFKA_TOPIC, 0, 1L,
                PARTITION_KEY, body("2", "null", "1"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("originConsumerId must be a non-blank JSON string when present");
    }

    private static EventTypeRegistry registry(EventUpgraderFactory upgraders) {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry(List.of(), upgraders);
        registry.register(TYPE, 1, ParityEvent.class);
        registry.register(TYPE, 2, ParityEvent.class);
        return registry;
    }

    private static EventUpgrader addCurrency() {
        return new EventUpgrader() {
            @Override
            public String eventType() {
                return TYPE;
            }

            @Override
            public int fromVersion() {
                return 1;
            }

            @Override
            public String upgrade(String json) {
                return json.replace("}", ",\"currency\":\"CNY\"}");
            }
        };
    }

    private static String body(String schemaVersion, String currency, String origin) {
        String currencyField = "null".equals(currency) ? "" : ",\"currency\":" + currency;
        return "{\"eventId\":\"e1\",\"timestamp\":\"2026-01-02T03:04:05Z\","
                + "\"eventType\":\"" + TYPE + "\",\"schemaVersion\":" + schemaVersion
                + ",\"topic\":\"orders\",\"partitionKey\":\"ar-1\",\"originConsumerId\":"
                + origin + ",\"payload\":{\"id\":\"e1\",\"raisedAt\":\"2026-01-02T03:04:05Z\""
                + currencyField + "}}";
    }

    private static RedisStreamProperties redisProperties() {
        RedisStreamProperties properties = new RedisStreamProperties();
        properties.setStreamKeyPrefix("event:stream:");
        return properties;
    }

    private static KafkaEventBusProperties kafkaProperties() {
        KafkaEventBusProperties properties = new KafkaEventBusProperties();
        properties.setTopicPrefix("wire.");
        return properties;
    }

    private static Throwable catchThrowable(ThrowingRunnable runnable) {
        try {
            runnable.run();
            return null;
        } catch (Throwable throwable) {
            return throwable;
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run();
    }

    private static final class CountingCodec implements EventJsonCodec {
        private final RuntimeException failure;
        private int calls;

        private CountingCodec(RuntimeException failure) {
            this.failure = failure;
        }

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
            calls++;
            if (failure != null) {
                throw failure;
            }
            return new ParityEvent("e1", Instant.parse("2026-01-02T03:04:05Z"), null);
        }
    }

    static final class ParityEvent implements DomainEvent {
        private String id;
        private Instant raisedAt;
        private String currency;

        ParityEvent() {
        }

        private ParityEvent(String id, Instant raisedAt, String currency) {
            this.id = id;
            this.raisedAt = raisedAt;
            this.currency = currency;
        }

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
