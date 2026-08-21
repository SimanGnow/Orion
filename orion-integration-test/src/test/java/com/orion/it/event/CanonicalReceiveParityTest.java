package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.event.codec.gson.CanonicalPayloadDecodingException;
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
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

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

    @ParameterizedTest(name = "{index}: {1}")
    @MethodSource("invalidCanonicalBodies")
    void allSharedMalformedInputsHaveTheSameContract(
            String invalidBody,
            String expectedMessage,
            Class<? extends Throwable> expectedCauseType) {
        Throwable redis = redisFailure(invalidBody, STREAM_KEY);
        Throwable kafka = kafkaFailure(invalidBody, KAFKA_TOPIC, PARTITION_KEY);

        assertThat(redis).isExactlyInstanceOf(IllegalArgumentException.class).hasMessage(expectedMessage);
        assertThat(kafka).isExactlyInstanceOf(redis.getClass()).hasMessage(expectedMessage);
        if (expectedCauseType == null) {
            assertThat(redis.getCause()).isNull();
            assertThat(kafka.getCause()).isNull();
        } else {
            assertThat(redis.getCause()).isInstanceOf(expectedCauseType);
            assertThat(kafka.getCause()).isExactlyInstanceOf(redis.getCause().getClass());
            assertThat(kafka.getCause()).hasMessage(redis.getCause().getMessage());
        }
    }

    @Test
    void payloadShapeFailurePrecedesBrokerMismatchOnBothAdapters() {
        String invalidBody = withField("payload", "[]");

        assertThat(redisFailure(invalidBody, "wrong-stream"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("payload must be a JSON object");
        assertThat(kafkaFailure(invalidBody, "wire.other", "other-key"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("payload must be a JSON object");
    }

    @Test
    void typedCauseIsRetainedAndOriginIsValidatedAfterDecode() {
        IllegalStateException original = new IllegalStateException("codec failed");
        RedisReceivedEventDeserializer redis = new RedisReceivedEventDeserializer(
                new CountingCodec(original), redisProperties());
        Throwable redisFailure = catchThrowable(
                () -> redis.deserialize(body("2", "null", "1"), STREAM_KEY, "1-0"));
        assertThat(redisFailure)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("canonical payload decode failed: eventType=" + TYPE + ", schemaVersion=2")
                .hasCause(original);

        KafkaReceivedEventDeserializer kafka = new KafkaReceivedEventDeserializer(
                new CountingCodec(original), kafkaProperties());
        Throwable kafkaFailure = catchThrowable(() -> kafka.deserialize(new ConsumerRecord<>(
                KAFKA_TOPIC, 0, 1L, PARTITION_KEY, body("2", "null", "1"))));
        assertThat(kafkaFailure)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(redisFailure.getMessage())
                .hasCause(original);

        KafkaReceivedEventDeserializer originValidation = new KafkaReceivedEventDeserializer(
                new CountingCodec(null), kafkaProperties());
        assertThatThrownBy(() -> originValidation.deserialize(new ConsumerRecord<>(KAFKA_TOPIC, 0, 1L,
                PARTITION_KEY, body("2", "null", "1"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("originConsumerId must be a non-blank JSON string when present");
    }

    @ParameterizedTest(name = "{index}: origin={0}")
    @MethodSource("invalidOrigins")
    void invalidOriginsHaveTheSameContractAfterTypedDecode(String invalidOrigin) {
        String invalidBody = withField("originConsumerId", invalidOrigin);

        assertEquivalentFailure(
                redisFailure(invalidBody, STREAM_KEY, new CountingCodec(null)),
                kafkaFailure(invalidBody, KAFKA_TOPIC, PARTITION_KEY, new CountingCodec(null)),
                IllegalArgumentException.class,
                "originConsumerId must be a non-blank JSON string when present",
                null);
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("typedFailureCases")
    void allTypedPayloadFailuresHaveTheSameContract(
            String description,
            String invalidBody,
            Supplier<EventJsonCodec> codecFactory,
            Class<? extends Throwable> expectedType,
            String expectedMessage,
            Class<? extends Throwable> expectedCauseType) {
        assertEquivalentFailure(
                redisFailure(invalidBody, STREAM_KEY, codecFactory.get()),
                kafkaFailure(invalidBody, KAFKA_TOPIC, PARTITION_KEY, codecFactory.get()),
                expectedType,
                expectedMessage,
                expectedCauseType);
    }

    private static Stream<Arguments> invalidCanonicalBodies() {
        Stream.Builder<Arguments> cases = Stream.builder();
        cases.add(Arguments.of(null, "canonical envelope must not be blank", null));
        cases.add(Arguments.of("  ", "canonical envelope must not be blank", null));
        cases.add(Arguments.of("{", "canonical envelope must be valid JSON", JsonParseException.class));
        cases.add(Arguments.of("[]", "canonical envelope must be a JSON object", null));

        for (String field : new String[]{"eventId", "eventType", "topic", "partitionKey"}) {
            String message = field + " must be a non-blank JSON string";
            cases.add(Arguments.of(withoutField(field), message, null));
            cases.add(Arguments.of(withField(field, "null"), message, null));
            cases.add(Arguments.of(withField(field, "1"), message, null));
            cases.add(Arguments.of(withField(field, "\" \""), message, null));
        }

        String timestampMessage = "timestamp must be a non-blank JSON string";
        cases.add(Arguments.of(withoutField("timestamp"), timestampMessage, null));
        cases.add(Arguments.of(withField("timestamp", "null"), timestampMessage, null));
        cases.add(Arguments.of(withField("timestamp", "1"), timestampMessage, null));
        cases.add(Arguments.of(withField("timestamp", "\" \""), timestampMessage, null));
        cases.add(Arguments.of(withField("timestamp", "\"not-an-instant\""),
                "timestamp must be an ISO-8601 instant", DateTimeParseException.class));

        String schemaMessage = "schemaVersion must be a positive 32-bit integer";
        cases.add(Arguments.of(withoutField("schemaVersion"), schemaMessage, null));
        for (String value : new String[]{"null", "\"1\"", "true", "0", "-1"}) {
            cases.add(Arguments.of(withField("schemaVersion", value), schemaMessage, null));
        }
        cases.add(Arguments.of(withField("schemaVersion", "1.5"), schemaMessage, ArithmeticException.class));
        cases.add(Arguments.of(withField("schemaVersion", "2147483648"), schemaMessage, ArithmeticException.class));

        cases.add(Arguments.of(withoutField("payload"), "payload must be a JSON object", null));
        cases.add(Arguments.of(withField("payload", "null"), "payload must be a JSON object", null));
        cases.add(Arguments.of(withField("payload", "[]"), "payload must be a JSON object", null));
        return cases.build();
    }

    private static Stream<String> invalidOrigins() {
        return Stream.of("\" \"", "true", "1");
    }

    private static Stream<Arguments> typedFailureCases() {
        String decodeFailure = "canonical payload decode failed: eventType=" + TYPE + ", schemaVersion=2";
        String missingType = "missing.event.Type";
        String missingTypeFailure = "canonical payload decode failed: eventType=" + missingType
                + ", schemaVersion=2";

        return Stream.of(
                Arguments.of("registry missing", body("2", "\"CNY\"", "null"),
                        (Supplier<EventJsonCodec>) GsonEventJsonCodec::new,
                        CanonicalPayloadDecodingException.class, decodeFailure, IllegalStateException.class),
                Arguments.of("unknown event type", withField("eventType", "\"" + missingType + "\""),
                        (Supplier<EventJsonCodec>) () -> new GsonEventJsonCodec(null,
                                new DefaultEventTypeRegistry()),
                        CanonicalPayloadDecodingException.class, missingTypeFailure, IllegalArgumentException.class),
                Arguments.of("missing upgrade link", body("1", "null", "null"),
                        (Supplier<EventJsonCodec>) CanonicalReceiveParityTest::missingUpgradeCodec,
                        CanonicalPayloadDecodingException.class,
                        "canonical payload decode failed: eventType=" + TYPE + ", schemaVersion=1",
                        IllegalStateException.class),
                Arguments.of("upgrader failure", body("1", "null", "null"),
                        (Supplier<EventJsonCodec>) CanonicalReceiveParityTest::failingUpgraderCodec,
                        CanonicalPayloadDecodingException.class,
                        "canonical payload decode failed: eventType=" + TYPE + ", schemaVersion=1",
                        IllegalStateException.class),
                Arguments.of("Gson failure", withPayloadField("raisedAt", "\"not-an-instant\""),
                        (Supplier<EventJsonCodec>) () -> new GsonEventJsonCodec(null,
                                registry(new EventUpgraderFactory())),
                        CanonicalPayloadDecodingException.class, decodeFailure, DateTimeParseException.class),
                Arguments.of("custom codec failure", body("2", "null", "null"),
                        (Supplier<EventJsonCodec>) () -> new CountingCodec(
                                new IllegalStateException("custom codec failed")),
                        CanonicalPayloadDecodingException.class, decodeFailure, IllegalStateException.class),
                Arguments.of("non-DomainEvent result", body("2", "null", "null"),
                        (Supplier<EventJsonCodec>) CanonicalReceiveParityTest::nonDomainEventCodec,
                        IllegalArgumentException.class,
                        "canonical payload must decode to DomainEvent: eventType=" + TYPE + ", schemaVersion=2",
                        null));
    }

    private static Throwable redisFailure(String invalidBody, String streamKey) {
        return redisFailure(invalidBody, streamKey, new CountingCodec(null));
    }

    private static Throwable redisFailure(String invalidBody, String streamKey, EventJsonCodec codec) {
        return catchThrowable(() -> new RedisReceivedEventDeserializer(codec, redisProperties())
                .deserialize(invalidBody, streamKey, "1-0"));
    }

    private static Throwable kafkaFailure(String invalidBody, String topic, String key) {
        return kafkaFailure(invalidBody, topic, key, new CountingCodec(null));
    }

    private static Throwable kafkaFailure(String invalidBody, String topic, String key, EventJsonCodec codec) {
        return catchThrowable(() -> new KafkaReceivedEventDeserializer(codec, kafkaProperties()).deserialize(
                new ConsumerRecord<>(topic, 0, 1L, key, invalidBody)));
    }

    private static void assertEquivalentFailure(
            Throwable redis,
            Throwable kafka,
            Class<? extends Throwable> expectedType,
            String expectedMessage,
            Class<? extends Throwable> expectedCauseType) {
        assertThat(redis).isExactlyInstanceOf(expectedType).hasMessage(expectedMessage);
        assertThat(kafka).isExactlyInstanceOf(expectedType).hasMessage(expectedMessage);
        if (expectedCauseType == null) {
            assertThat(redis.getCause()).isNull();
            assertThat(kafka.getCause()).isNull();
            return;
        }
        assertThat(redis.getCause()).isExactlyInstanceOf(expectedCauseType);
        assertThat(kafka.getCause()).isExactlyInstanceOf(expectedCauseType);
        assertThat(kafka.getCause()).hasMessage(redis.getCause().getMessage());
    }

    private static String withoutField(String field) {
        JsonObject root = validRoot();
        root.remove(field);
        return root.toString();
    }

    private static String withField(String field, String value) {
        JsonObject root = validRoot();
        root.add(field, JsonParser.parseString(value));
        return root.toString();
    }

    private static String withPayloadField(String field, String value) {
        JsonObject root = validRoot();
        root.getAsJsonObject("payload").add(field, JsonParser.parseString(value));
        return root.toString();
    }

    private static JsonObject validRoot() {
        return JsonParser.parseString(body("2", "\"CNY\"", "null")).getAsJsonObject();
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

    private static EventJsonCodec missingUpgradeCodec() {
        EventUpgraderFactory upgraders = new EventUpgraderFactory(List.of(addCurrency()));
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry(List.of(), upgraders);
        registry.register(TYPE, 1, ParityEvent.class);
        registry.register(TYPE, 3, ParityEvent.class);
        return new GsonEventJsonCodec(null, registry);
    }

    private static EventJsonCodec failingUpgraderCodec() {
        EventUpgrader failing = new EventUpgrader() {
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
                throw new IllegalStateException("upgrader failed");
            }
        };
        EventUpgraderFactory upgraders = new EventUpgraderFactory(List.of(failing));
        return new GsonEventJsonCodec(null, registry(upgraders));
    }

    private static EventJsonCodec nonDomainEventCodec() {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();
        registry.register(TYPE, 2, NonDomainPayload.class);
        return new GsonEventJsonCodec(null, registry);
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

    static final class NonDomainPayload {
        private String id;
    }
}
