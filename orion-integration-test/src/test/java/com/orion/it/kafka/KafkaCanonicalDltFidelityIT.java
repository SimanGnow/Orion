package com.orion.it.kafka;

import com.orion.api.event.DomainEvent;
import com.orion.event.codec.gson.GsonEventJsonCodec;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.EventTopicProvider;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import com.orion.it.fixture.KafkaContainerFixture;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * U7 Task 10：真实 Kafka canonical receive 的 retry/DLT/offset fidelity。
 *
 * <p>该测试只覆盖 U7 审计中尚无现有 broker 断言的行为，不恢复 U5 退役的旧 Integration fixture。</p>
 */
@SpringBootTest(classes = KafkaCanonicalDltFidelityIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class KafkaCanonicalDltFidelityIT {

    private static final String GROUP = "u7-canonical-dlt-" + UUID.randomUUID();
    private static final int MAX_ATTEMPTS = 3;
    private static final String EVENT_TYPE = "u7.retry-event";
    private static final String RETRY_TOPIC = "u7.retry";
    private static final String RECOVER_TOPIC = "u7.recover";
    private static final String DLT_SUFFIX = ".dlt";
    private static final Set<String> TOPICS = Set.of(RETRY_TOPIC, RECOVER_TOPIC);

    @Container
    static final KafkaContainer KAFKA = KafkaContainerFixture.newContainer();

    static {
        KAFKA.start();
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            List<NewTopic> topics = new ArrayList<>();
            TOPICS.forEach(topic -> {
                topics.add(new NewTopic(topic, 1, (short) 1));
                topics.add(new NewTopic(topic + DLT_SUFFIX, 1, (short) 1));
            });
            admin.createTopics(topics).all().get(15, TimeUnit.SECONDS);
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to provision U7 Kafka retry/DLT topics", failure);
        }
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("orion.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("orion.kafka.consumer-group", () -> GROUP);
        registry.add("orion.kafka.max-attempts", () -> MAX_ATTEMPTS);
        registry.add("orion.kafka.retry-interval-ms", () -> 200);
        registry.add("orion.kafka.dlt-max-block-ms", () -> 2000);
        registry.add("orion.kafka.dlt-suffix", () -> DLT_SUFFIX);
    }

    @SpringBootConfiguration
    @EnableConfigurationProperties(KafkaEventBusProperties.class)
    @ImportAutoConfiguration(KafkaConsumerAutoConfig.class)
    static class TestApplication {

        @Bean
        EventJsonCodec eventJsonCodec() {
            DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry(
                    List.of(), new EventUpgraderFactory(List.of(statusUpgrader())));
            registry.register(EVENT_TYPE, 1, RetryEvent.class);
            registry.register(EVENT_TYPE, 2, RetryEvent.class);
            return new GsonEventJsonCodec(null, registry);
        }

        private static EventUpgrader statusUpgrader() {
            return new EventUpgrader() {
                @Override
                public String eventType() {
                    return EVENT_TYPE;
                }

                @Override
                public int fromVersion() {
                    return 1;
                }

                @Override
                public String upgrade(String json) {
                    return json.replace("}", ",\"status\":\"upgraded\"}");
                }
            };
        }

        @Bean
        EventTopicProvider eventTopicProvider() {
            return () -> TOPICS;
        }

        @Bean
        CountingConsumer receivedEventConsumer() {
            return new CountingConsumer();
        }
    }

    @Autowired
    private CountingConsumer consumer;

    @Test
    void persistentFailureSendsCanonicalRecordToDltWithCauseHeaderAndAdvancesOffset() throws Exception {
        String eventId = "poison-" + UUID.randomUUID();
        consumer.failAlways(eventId);
        String envelope = canonicalEnvelope(eventId, RETRY_TOPIC);
        RecordMetadata sent = send(RETRY_TOPIC, envelope, "trace-" + eventId);

        Awaitility.await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(consumer.attempts(eventId)).isEqualTo(MAX_ATTEMPTS));
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(committedOffset(RETRY_TOPIC)).isGreaterThan(sent.offset()));

        List<ConsumerRecord<String, String>> dlt = consumeAll(RETRY_TOPIC + DLT_SUFFIX, Duration.ofSeconds(3));
        assertThat(dlt).hasSize(1);
        assertThat(dlt.get(0).value()).isEqualTo(envelope);
        assertThat(dlt.get(0).headers().lastHeader("traceId")).satisfies(header -> {
            assertThat(header).isNotNull();
            assertThat(new String(header.value(), StandardCharsets.UTF_8))
                    .isEqualTo("trace-" + eventId);
        });
        assertThat(dlt.stream().flatMap(record -> java.util.stream.StreamSupport.stream(
                        record.headers().spliterator(), false))
                .anyMatch(this::isFailureHeader))
                .as("DLT retains an exception header")
                .isTrue();
        assertThat(consumer.attempts(eventId)).isEqualTo(MAX_ATTEMPTS);
    }

    @Test
    void retryKeepsOffsetUncommittedThenSuccessfulAttemptCommitsWithoutDlt() throws Exception {
        String eventId = "recover-" + UUID.randomUUID();
        consumer.failFirst(eventId, MAX_ATTEMPTS - 1);
        consumer.holdSecondAttempt();
        RecordMetadata sent = send(RECOVER_TOPIC, canonicalEnvelope(eventId, RECOVER_TOPIC), null);

        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(consumer.secondAttemptEntered()).isTrue());
        assertThat(committedOffset(RECOVER_TOPIC)).isLessThanOrEqualTo(sent.offset());

        consumer.releaseSecondAttempt();
        Awaitility.await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(consumer.attempts(eventId)).isEqualTo(MAX_ATTEMPTS));
        assertThat(consumer.successes(eventId)).isEqualTo(1);
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(committedOffset(RECOVER_TOPIC)).isGreaterThan(sent.offset()));
        assertThat(consumeAll(RECOVER_TOPIC + DLT_SUFFIX, Duration.ofSeconds(2))).isEmpty();

        ReceivedEventEnvelope<?> received = consumer.envelope(eventId);
        assertThat(received).isNotNull();
        assertThat(received.schemaVersion()).isEqualTo(1);
        assertThat(received.topic()).isEqualTo(RECOVER_TOPIC);
        assertThat(received.partitionKey()).isEqualTo("aggregate-1");
        assertThat(received.payload()).isInstanceOf(RetryEvent.class);
        assertThat(((RetryEvent) received.payload()).status).isEqualTo("upgraded");
        assertThat(received.brokerPosition()).isEqualTo(new BrokerPosition(
                "kafka:" + RECOVER_TOPIC + ":" + sent.partition(), Long.toString(sent.offset()),
                BrokerPosition.Kind.KAFKA_OFFSET));
    }

    private boolean isFailureHeader(Header header) {
        return header.key().toLowerCase().contains("exception")
                && header.value() != null
                && new String(header.value(), StandardCharsets.UTF_8).contains("IllegalStateException");
    }

    private static RecordMetadata send(String topic, String value, String traceId) throws Exception {
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.ACKS_CONFIG, "all");
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(properties)) {
            ProducerRecord<String, String> record = new ProducerRecord<>(topic, "aggregate-1", value);
            if (traceId != null) {
                record.headers().add("traceId", traceId.getBytes(StandardCharsets.UTF_8));
            }
            return producer.send(record).get(15, TimeUnit.SECONDS);
        }
    }

    private static String canonicalEnvelope(String eventId, String topic) {
        return "{\"eventId\":\"" + eventId + "\","
                + "\"timestamp\":\"2026-08-21T01:02:03Z\","
                + "\"eventType\":\"" + EVENT_TYPE + "\",\"schemaVersion\":1,"
                + "\"topic\":\"" + topic + "\",\"partitionKey\":\"aggregate-1\","
                + "\"originConsumerId\":\"origin-A\","
                + "\"payload\":{\"id\":\"" + eventId
                + "\",\"raisedAt\":\"2026-08-21T01:02:03Z\"}}";
    }

    private static long committedOffset(String topic) throws Exception {
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            Map<TopicPartition, OffsetAndMetadata> offsets = admin.listConsumerGroupOffsets(GROUP)
                    .partitionsToOffsetAndMetadata().get();
            OffsetAndMetadata offset = offsets.get(new TopicPartition(topic, 0));
            return offset == null ? -1 : offset.offset();
        }
    }

    private static List<ConsumerRecord<String, String>> consumeAll(String topic, Duration idleTimeout) {
        Map<String, Object> properties = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, GROUP + "-reader-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<ConsumerRecord<String, String>> records = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            TopicPartition partition = new TopicPartition(topic, 0);
            consumer.assign(List.of(partition));
            consumer.seekToBeginning(List.of(partition));
            long deadline = System.nanoTime() + idleTimeout.plusSeconds(2).toNanos();
            long lastRecord = System.nanoTime();
            while (System.nanoTime() < deadline
                    && System.nanoTime() - lastRecord < idleTimeout.toNanos()) {
                var batch = consumer.poll(Duration.ofMillis(250));
                if (!batch.isEmpty()) {
                    batch.forEach(records::add);
                    lastRecord = System.nanoTime();
                }
            }
        }
        return records;
    }

    static final class CountingConsumer implements ReceivedEventConsumer {
        private final Map<String, AtomicInteger> attempts = new ConcurrentHashMap<>();
        private final Map<String, AtomicInteger> successes = new ConcurrentHashMap<>();
        private final Map<String, ReceivedEventEnvelope<?>> envelopes = new ConcurrentHashMap<>();
        private final Map<String, Integer> failFirst = new ConcurrentHashMap<>();
        private final Set<String> failAlways = ConcurrentHashMap.newKeySet();
        private volatile CountDownLatch secondAttemptGate;
        private volatile CountDownLatch secondAttemptEntered;

        @Override
        public void consume(ReceivedEventEnvelope<? extends DomainEvent> envelope) {
            String eventId = envelope.eventId();
            envelopes.put(eventId, envelope);
            int attempt = attempts.computeIfAbsent(eventId, ignored -> new AtomicInteger()).incrementAndGet();
            if (attempt > 1 && secondAttemptGate != null) {
                secondAttemptEntered.countDown();
                try {
                    secondAttemptGate.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            if (failAlways.contains(eventId)
                    || attempt <= failFirst.getOrDefault(eventId, 0)) {
                throw new IllegalStateException("test-induced failure: " + eventId);
            }
            successes.computeIfAbsent(eventId, ignored -> new AtomicInteger()).incrementAndGet();
        }

        void failAlways(String eventId) {
            failAlways.add(eventId);
        }

        void failFirst(String eventId, int attempts) {
            failFirst.put(eventId, attempts);
        }

        void holdSecondAttempt() {
            secondAttemptGate = new CountDownLatch(1);
            secondAttemptEntered = new CountDownLatch(1);
        }

        boolean secondAttemptEntered() {
            return secondAttemptEntered != null && secondAttemptEntered.getCount() == 0;
        }

        void releaseSecondAttempt() {
            secondAttemptGate.countDown();
            secondAttemptGate = null;
            secondAttemptEntered = null;
        }

        int attempts(String eventId) {
            return attempts.getOrDefault(eventId, new AtomicInteger()).get();
        }

        int successes(String eventId) {
            return successes.getOrDefault(eventId, new AtomicInteger()).get();
        }

        ReceivedEventEnvelope<?> envelope(String eventId) {
            return envelopes.get(eventId);
        }
    }

    public static final class RetryEvent implements DomainEvent {
        private String id;
        private Instant raisedAt;
        private String status;

        public RetryEvent() {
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
