package com.orion.it.benchmark;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.api.event.DomainEvent;
import com.orion.event.core.codec.EventJsonCodec;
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

import java.lang.reflect.Constructor;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * U7 receive-path benchmark.  The benchmark profile is deliberately separate from correctness tests.
 * Codec implementations are selected by FQN so the legacy baseline and terminal candidate use this
 * exact same test class and fixture bytes.
 */
class CanonicalReceiveDecodeBenchmark {

    private static final String TYPE = "u7.benchmark.event";
    private static final String TOPIC = "u7-benchmark";
    private static final String TIMESTAMP = "2026-01-02T03:04:05Z";
    private static final int FIXTURE_COUNT = 256;
    private static final int WARMUP_BATCHES = 10;
    private static final int MEASURE_BATCHES = 9;
    private static final int SMALL_BATCH_SIZE = 10_000;
    private static final int LARGE_BATCH_SIZE = 2_000;
    private static final long NANOS_PER_SECOND = 1_000_000_000L;
    private static final Gson FIXTURE_GSON = new GsonBuilder()
            .disableHtmlEscaping()
            .create();

    private static volatile long blackhole;

    @Test
    void measureCanonicalReceiveDecode() throws Exception {
        String redisCodecClass = requiredProperty("orion.benchmark.redis-codec-class");
        String kafkaCodecClass = requiredProperty("orion.benchmark.kafka-codec-class");

        EventUpgraderFactory upgraders = new EventUpgraderFactory(List.of(currencyUpgrader()));
        EventTypeRegistry registry = benchmarkRegistry(upgraders);
        EventJsonCodec redisCodec = instantiateCodec(redisCodecClass, upgraders, registry);
        EventJsonCodec kafkaCodec = instantiateCodec(kafkaCodecClass, upgraders, registry);

        RedisStreamProperties redisProperties = new RedisStreamProperties();
        redisProperties.setStreamKeyPrefix("event:stream:");
        String streamKey = redisProperties.buildStreamKey(TOPIC);
        RedisReceivedEventDeserializer redis = new RedisReceivedEventDeserializer(redisCodec, redisProperties);

        KafkaEventBusProperties kafkaProperties = new KafkaEventBusProperties();
        kafkaProperties.setTopicPrefix("wire.");
        String kafkaTopic = kafkaProperties.buildTopic(TOPIC);
        KafkaReceivedEventDeserializer kafka = new KafkaReceivedEventDeserializer(kafkaCodec, kafkaProperties);

        System.out.printf(Locale.ROOT, "U7 benchmark codecs: redis=%s kafka=%s%n", redisCodecClass, kafkaCodecClass);
        for (int payloadBytes : new int[]{1_024, 16_384}) {
            for (SchemaMode mode : SchemaMode.values()) {
                List<Fixture> fixtures = fixtures(payloadBytes, mode);
                List<ConsumerRecord<String, String>> records = kafkaRecords(kafkaTopic, fixtures);
                measureRedis(redis, streamKey, fixtures, payloadBytes, mode);
                measureKafka(kafka, records, payloadBytes, mode);
            }
        }

        assertThat(blackhole).isNotZero();
    }

    private static EventTypeRegistry benchmarkRegistry(EventUpgraderFactory upgraders) {
        DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry(List.of(), upgraders);
        registry.register(TYPE, 1, BenchmarkEvent.class);
        registry.register(TYPE, 2, BenchmarkEvent.class);
        return registry;
    }

    private static EventUpgrader currencyUpgrader() {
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
                JsonObject payload = JsonParser.parseString(json).getAsJsonObject();
                payload.addProperty("currency", "CNY");
                return FIXTURE_GSON.toJson(payload);
            }
        };
    }

    private static EventJsonCodec instantiateCodec(
            String className,
            EventUpgraderFactory upgraders,
            EventTypeRegistry registry) throws Exception {
        Class<?> codecType = Class.forName(className);
        Constructor<?> constructor = codecType.getConstructor(EventUpgraderFactory.class, EventTypeRegistry.class);
        Object codec = constructor.newInstance(upgraders, registry);
        assertThat(codec).isInstanceOf(EventJsonCodec.class);
        return (EventJsonCodec) codec;
    }

    private static List<Fixture> fixtures(int payloadBytes, SchemaMode mode) {
        List<Fixture> fixtures = new ArrayList<>(FIXTURE_COUNT);
        for (int i = 0; i < FIXTURE_COUNT; i++) {
            String eventId = "u7-event-" + i;
            JsonObject payload = new JsonObject();
            payload.addProperty("id", eventId);
            payload.addProperty("raisedAt", TIMESTAMP);
            payload.addProperty("filler", fixedAscii(payloadBytes));
            if (mode == SchemaMode.LATEST) {
                payload.addProperty("currency", "CNY");
            }

            JsonObject root = new JsonObject();
            root.addProperty("eventId", eventId);
            root.addProperty("timestamp", TIMESTAMP);
            root.addProperty("eventType", TYPE);
            root.addProperty("schemaVersion", mode.schemaVersion);
            root.addProperty("topic", TOPIC);
            root.addProperty("partitionKey", "partition-key");
            root.add("payload", payload);
            fixtures.add(new Fixture(eventId, FIXTURE_GSON.toJson(root)));
        }
        return List.copyOf(fixtures);
    }

    private static String fixedAscii(int length) {
        char[] chars = new char[length];
        Arrays.fill(chars, 'x');
        return new String(chars);
    }

    private static List<ConsumerRecord<String, String>> kafkaRecords(
            String topic,
            List<Fixture> fixtures) {
        List<ConsumerRecord<String, String>> records = new ArrayList<>(fixtures.size());
        for (int i = 0; i < fixtures.size(); i++) {
            Fixture fixture = fixtures.get(i);
            records.add(new ConsumerRecord<>(topic, 1, i, "partition-key", fixture.body));
        }
        return List.copyOf(records);
    }

    private static void measureRedis(
            RedisReceivedEventDeserializer deserializer,
            String streamKey,
            List<Fixture> fixtures,
            int payloadBytes,
            SchemaMode mode) {
        int batchSize = batchSize(payloadBytes);
        for (int i = 0; i < WARMUP_BATCHES; i++) {
            runRedisBatch(deserializer, streamKey, fixtures, batchSize);
        }
        double[] samples = new double[MEASURE_BATCHES];
        for (int i = 0; i < MEASURE_BATCHES; i++) {
            long started = System.nanoTime();
            runRedisBatch(deserializer, streamKey, fixtures, batchSize);
            samples[i] = (double) (System.nanoTime() - started) / batchSize;
        }
        printMetrics("redis", payloadBytes, mode, batchSize, samples);
    }

    private static void measureKafka(
            KafkaReceivedEventDeserializer deserializer,
            List<ConsumerRecord<String, String>> records,
            int payloadBytes,
            SchemaMode mode) {
        int batchSize = batchSize(payloadBytes);
        for (int i = 0; i < WARMUP_BATCHES; i++) {
            runKafkaBatch(deserializer, records, batchSize);
        }
        double[] samples = new double[MEASURE_BATCHES];
        for (int i = 0; i < MEASURE_BATCHES; i++) {
            long started = System.nanoTime();
            runKafkaBatch(deserializer, records, batchSize);
            samples[i] = (double) (System.nanoTime() - started) / batchSize;
        }
        printMetrics("kafka", payloadBytes, mode, batchSize, samples);
    }

    private static void runRedisBatch(
            RedisReceivedEventDeserializer deserializer,
            String streamKey,
            List<Fixture> fixtures,
            int batchSize) {
        long checksum = 0;
        for (int i = 0; i < batchSize; i++) {
            Fixture fixture = fixtures.get(i % FIXTURE_COUNT);
            ReceivedEventEnvelope<? extends DomainEvent> envelope =
                    deserializer.deserialize(fixture.body, streamKey, "1-" + (i % FIXTURE_COUNT));
            checksum = checksum * 31 + envelope.eventId().hashCode() + envelope.payload().getId().length();
        }
        blackhole = checksum;
    }

    private static void runKafkaBatch(
            KafkaReceivedEventDeserializer deserializer,
            List<ConsumerRecord<String, String>> records,
            int batchSize) {
        long checksum = 0;
        for (int i = 0; i < batchSize; i++) {
            ReceivedEventEnvelope<? extends DomainEvent> envelope =
                    deserializer.deserialize(records.get(i % FIXTURE_COUNT));
            checksum = checksum * 31 + envelope.eventId().hashCode() + envelope.payload().getId().length();
        }
        blackhole = checksum;
    }

    private static void printMetrics(
            String adapter,
            int payloadBytes,
            SchemaMode mode,
            int batchSize,
            double[] samples) {
        double[] sorted = Arrays.copyOf(samples, samples.length);
        Arrays.sort(sorted);
        double median = sorted[sorted.length / 2];
        double min = sorted[0];
        double max = sorted[sorted.length - 1];
        double opsPerSecond = NANOS_PER_SECOND / median;
        double dispersion = (max - min) / median * 100.0;
        System.out.printf(Locale.ROOT,
                "U7 benchmark adapter=%s payloadBytes=%d mode=%s iterations=%d "
                        + "samplesNsPerOp=%s medianNsPerOp=%.2f opsPerSecond=%.2f minNsPerOp=%.2f "
                        + "maxNsPerOp=%.2f dispersionPct=%.2f%n",
                adapter, payloadBytes, mode.label, batchSize, Arrays.toString(sorted), median,
                opsPerSecond, min, max, dispersion);
    }

    private static int batchSize(int payloadBytes) {
        return payloadBytes <= 1_024 ? SMALL_BATCH_SIZE : LARGE_BATCH_SIZE;
    }

    private static String requiredProperty(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing required benchmark property: " + name);
        }
        return value;
    }

    private enum SchemaMode {
        LATEST(2, "latest"),
        UPGRADE(1, "v1-to-v2");

        private final int schemaVersion;
        private final String label;

        SchemaMode(int schemaVersion, String label) {
            this.schemaVersion = schemaVersion;
            this.label = label;
        }
    }

    private record Fixture(String eventId, String body) {
        private Fixture {
            Objects.requireNonNull(eventId, "eventId");
            Objects.requireNonNull(body, "body");
        }
    }

    public static final class BenchmarkEvent implements DomainEvent {
        private String id;
        private Instant raisedAt;
        private String filler;
        private String currency;

        public BenchmarkEvent() {
        }

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }

        public String getFiller() {
            return filler;
        }

        public String getCurrency() {
            return currency;
        }
    }
}
