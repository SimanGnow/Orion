package com.orion.it.kafka;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.IntegrationHandler;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.KafkaConsumerEndpointRegistrar;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import com.orion.it.fixture.KafkaContainerFixture;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K4 DLT 死信 + 重试恢复 Testcontainers 真 broker IT（验收①②③④⑥）。
 *
 * <p>真 Kafka（禁 mock broker）：①持续失败达 {@code max-attempts}（=3）-> record 落死信 topic；
 * ②重试内 offset 不推进、重投，末次成功则不触发 DLT；③DLT 保留原 payload + 失败原因 header；
 * ④正常消费不触发 DLT；⑥DLT 后 offset 推进、不无限重投（{@code commitRecovered=true} 钉死）。
 *
 * <p>本 IT 提供 {@code KafkaTemplate} bean -> 触发 {@code @ConditionalOnBean(KafkaTemplate)} 的 error handler
 * （K3 IT 无 KafkaTemplate -> 无 error handler -> K3 行为，回归不破）。{@code autoCreate=false}（默认），业务 + DLT topic
 * 经 AdminClient 预建（autoCreate=true 由 {@code KafkaTopicProvisionerIT} 验收⑤）。
 */
@SpringBootTest(classes = KafkaDltRecoveryIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class KafkaDltRecoveryIT {

    private static final String GROUP = "k4-dlt-recovery";
    private static final int MAX_ATTEMPTS = 3;
    private static final String DLT_SUFFIX = ".dlt";
    private static final String NORMAL_TOPIC = "k4.normal";
    private static final String POISON_TOPIC = "k4.poison";
    private static final String RECOVER_TOPIC = "k4.recover";
    private static final Set<String> TOPICS = Set.of(NORMAL_TOPIC, POISON_TOPIC, RECOVER_TOPIC);
    private static final Set<String> DLT_TOPICS = Set.of(
            NORMAL_TOPIC + DLT_SUFFIX, POISON_TOPIC + DLT_SUFFIX, RECOVER_TOPIC + DLT_SUFFIX);
    private static final EventJsonCodec ENVELOPE_CODEC = new GsonEventJsonCodec();

    @Container
    static final KafkaContainer KAFKA = KafkaContainerFixture.newContainer();

    static {
        KAFKA.start();
        createTopics();
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("orion.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("orion.kafka.consumer-group", () -> GROUP);
        registry.add("orion.kafka.max-attempts", () -> MAX_ATTEMPTS);
        registry.add("orion.kafka.retry-interval-ms", () -> 0);
    }

    @SpringBootConfiguration
    @EnableConfigurationProperties(KafkaEventBusProperties.class)
    @ImportAutoConfiguration(KafkaConsumerAutoConfig.class)
    static class TestApp {

        @Bean
        EventJsonCodec eventJsonCodec() {
            return new GsonEventJsonCodec();
        }

        @Bean
        IntegrationEventTopicProvider topicProvider() {
            return () -> TOPICS;
        }

        @Bean
        IntegrationEventTypeResolver typeResolver() {
            return topic -> TOPICS.contains(topic) ? DltEvent.class : null;
        }

        @Bean
        DuplicateRejectingRepository receivedEventRepository() {
            return new DuplicateRejectingRepository();
        }

        @Bean
        CountingHandler countingHandler() {
            return new CountingHandler();
        }

        /** K4：提供 KafkaTemplate -> 触发 @ConditionalOnBean(KafkaTemplate) 的 DLT error handler。 */
        @Bean
        KafkaTemplate<String, String> kafkaTemplate() {
            DefaultKafkaProducerFactory<String, String> factory = new DefaultKafkaProducerFactory<>(Map.of(
                    ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                    ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                    ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                    ProducerConfig.ACKS_CONFIG, "all"));
            return new KafkaTemplate<>(factory);
        }

        @Bean
        IntegrationEventConsumer integrationEventConsumer(
                DuplicateRejectingRepository repository,
                CountingHandler handler) {
            IntegrationEventHandlerInvoker invoker = new IntegrationEventHandlerInvoker(repository, GROUP);
            invoker.registerHandler(handler);
            return eventData -> {
                DltEvent event = (DltEvent) eventData.getPayload();
                handler.recordAttempt(event.name);
                if (handler.shouldFail(event.name)) {
                    throw new IllegalStateException("test-induced failure: " + event.name);
                }
                invoker.consume(eventData);
            };
        }
    }

    @Autowired
    private CountingHandler handler;

    @Autowired
    private KafkaConsumerEndpointRegistrar registrar;

    // ---------- ①③⑥ 持续失败 -> DLT（原 payload + 失败 header），offset 推进不无限重投 ----------
    @Test
    void persistentFailureSendsRecordToDltWithPayloadAndHeaderAndAdvancesOffset() throws Exception {
        String name = "poison-" + UUID.randomUUID();
        handler.fail(name);
        String envelope = envelope(new DltEvent(name));
        RecordMetadata metadata = send(POISON_TOPIC, envelope);

        // ① 持续失败达 max-attempts（FixedBackOff(0, maxAttempts-1) -> 总投递 = maxAttempts）后落 DLT
        Awaitility.await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(handler.attempts(name)).isEqualTo(MAX_ATTEMPTS));

        // ⑥ DLT 后 offset 推进（commitRecovered=true），不无限重投；attempts 稳定在 max-attempts
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(committedOffset(POISON_TOPIC))
                        .isGreaterThan(metadata.offset()));

        ConsumerRecord<String, String> dlt = consumeFirst(POISON_TOPIC + DLT_SUFFIX, Duration.ofSeconds(10));
        assertThat(dlt).as("① 死信 topic 应收到失败 record").isNotNull();
        // ③ DLT 保留原 payload（DeadLetterPublishingRecoverer 默认透传原 record value）
        assertThat(dlt.value()).isEqualTo(envelope);
        // ③ DLT 含失败原因 header（DeadLetterPublishingRecoverer 默认加 exception header；键名跨版本取 contains + 值含异常类）
        boolean hasFailureHeader = false;
        for (Header h : dlt.headers()) {
            if (h.key().contains("exception") && h.value() != null
                    && new String(h.value(), StandardCharsets.UTF_8).contains("IllegalStateException")) {
                hasFailureHeader = true;
                break;
            }
        }
        assertThat(hasFailureHeader).as("③ DLT 应含失败原因 header（IllegalStateException）").isTrue();
        // ⑥ DLT 恰好 1 条（不无限重投）
        assertThat(handler.attempts(name)).as("⑥ 不无限重投：attempts 稳定在 max-attempts").isEqualTo(MAX_ATTEMPTS);
    }

    // ---------- ② 重试内 offset 不推进、重投；末次成功不触发 DLT ----------
    @Test
    void withinRetryLimitRedeliveredThenSucceedsWithoutDlt() throws Exception {
        String name = "recover-" + UUID.randomUUID();
        // 失败前 2 次，第 3 次（== max-attempts 末次）成功 -> 重试机制生效、不触发 DLT
        handler.failFirst(name, MAX_ATTEMPTS - 1);
        RecordMetadata metadata = send(RECOVER_TOPIC, envelope(new DltEvent(name)));

        // 重试内重投：attempts 达到 max-attempts（第 3 次成功）
        Awaitility.await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(handler.attempts(name)).isEqualTo(MAX_ATTEMPTS));
        assertThat(handler.successes(name)).as("末次成功后 handler.successes==1").isEqualTo(1);

        // 末次成功 -> ack -> offset 推进
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(committedOffset(RECOVER_TOPIC))
                        .isGreaterThan(metadata.offset()));

        // 不触发 DLT：RECOVER DLT topic 无消息
        ConsumerRecord<String, String> dlt = consumeFirst(RECOVER_TOPIC + DLT_SUFFIX, Duration.ofSeconds(3));
        assertThat(dlt).as("② 重试内成功不应触发 DLT").isNull();
    }

    // ---------- ④ 正常消费不触发 DLT ----------
    @Test
    void successfulConsumptionDoesNotTriggerDlt() throws Exception {
        String name = "normal-" + UUID.randomUUID();
        send(NORMAL_TOPIC, envelope(new DltEvent(name)));

        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(handler.successes(name)).isEqualTo(1));

        ConsumerRecord<String, String> dlt = consumeFirst(NORMAL_TOPIC + DLT_SUFFIX, Duration.ofSeconds(3));
        assertThat(dlt).as("④ 正常消费不应触发 DLT").isNull();
    }

    private static void createTopics() {
        Properties properties = new Properties();
        properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (AdminClient admin = AdminClient.create(properties)) {
            List<NewTopic> topics = new ArrayList<>();
            TOPICS.forEach(t -> topics.add(new NewTopic(t, 1, (short) 1)));
            DLT_TOPICS.forEach(t -> topics.add(new NewTopic(t, 1, (short) 1)));
            admin.createTopics(topics).all().get();
        } catch (Exception exception) {
            throw new IllegalStateException("无法创建 K4 Kafka 测试 topic", exception);
        }
    }

    private static RecordMetadata send(String topic, String envelope) throws Exception {
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.ACKS_CONFIG, "all");
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(properties)) {
            return producer.send(new ProducerRecord<>(topic, "aggregate-1", envelope)).get();
        }
    }

    private static String envelope(DltEvent event) {
        return "{\"eventId\":\"" + event.getId() + "\",\"timestamp\":\""
                + event.getRaisedAt() + "\",\"payload\":" + ENVELOPE_CODEC.encode(event) + "}";
    }

    private static long committedOffset(String topic) throws Exception {
        Properties properties = new Properties();
        properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (AdminClient admin = AdminClient.create(properties)) {
            Map<TopicPartition, OffsetAndMetadata> offsets =
                    admin.listConsumerGroupOffsets(GROUP).partitionsToOffsetAndMetadata().get();
            OffsetAndMetadata offset = offsets.get(new TopicPartition(topic, 0));
            return offset == null ? -1L : offset.offset();
        }
    }

    /** 消费 topic 分区 0 的第一条消息（seek-to-beginning）；超时无消息返回 null（用于「DLT 空」断言）。 */
    private static ConsumerRecord<String, String> consumeFirst(String topic, Duration timeout) {
        Properties properties = new Properties();
        properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "k4-dlt-reader-" + UUID.randomUUID());
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        TopicPartition partition = new TopicPartition(topic, 0);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            consumer.assign(List.of(partition));
            consumer.seekToBeginning(List.of(partition));
            long deadline = System.currentTimeMillis() + timeout.toMillis();
            while (System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                if (!records.isEmpty()) {
                    return records.iterator().next();
                }
            }
            return null;
        }
    }

    static final class DuplicateRejectingRepository implements ReceivedEventRepository {
        private final Set<String> received = ConcurrentHashMap.newKeySet();

        @Override
        public void save(IntegrationEventData<?> eventData, String consumerId) {
            if (!received.add(consumerId + "::" + eventData.getEventId())) {
                throw new DataIntegrityViolationException("duplicate received event");
            }
        }

        @Override
        public boolean exists(String consumerId, String eventId) {
            return received.contains(consumerId + "::" + eventId);
        }
    }

    static final class CountingHandler implements IntegrationHandler<DltEvent> {
        private final Map<String, AtomicInteger> attempts = new ConcurrentHashMap<>();
        private final Map<String, AtomicInteger> successes = new ConcurrentHashMap<>();
        private final Set<String> permanentFailures = ConcurrentHashMap.newKeySet();
        private final Map<String, Integer> failFirst = new ConcurrentHashMap<>();

        void recordAttempt(String name) {
            attempts.computeIfAbsent(name, ignored -> new AtomicInteger()).incrementAndGet();
        }

        /** 永久失败（poison）-> DLT。 */
        void fail(String name) {
            permanentFailures.add(name);
        }

        /** 前 n 次失败、第 n+1 次成功（重试内恢复，不触发 DLT）。 */
        void failFirst(String name, int n) {
            failFirst.put(name, n);
        }

        boolean shouldFail(String name) {
            Integer n = failFirst.get(name);
            if (n != null) {
                // attempts 含本次：<= n 失败，> n（第 n+1 次）成功
                return attempts(name) <= n;
            }
            return permanentFailures.contains(name);
        }

        int attempts(String name) {
            return attempts.getOrDefault(name, new AtomicInteger()).get();
        }

        int successes(String name) {
            return successes.getOrDefault(name, new AtomicInteger()).get();
        }

        @Override
        public void handle(DltEvent event) {
            successes.computeIfAbsent(event.name, ignored -> new AtomicInteger()).incrementAndGet();
        }
    }

    static final class DltEvent extends IntegrationEvent {
        String name;

        DltEvent() {
        }

        DltEvent(String name) {
            this.name = name;
        }
    }
}
