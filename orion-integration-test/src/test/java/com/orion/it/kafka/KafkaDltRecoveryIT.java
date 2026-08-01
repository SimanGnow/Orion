package com.orion.it.kafka;

import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.KafkaDltProducerHolder;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import com.orion.it.fixture.KafkaContainerFixture;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.RetryListener;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K4 DLT 死信 + 重试恢复 Testcontainers 真 broker IT（验收①②③④⑥ + DLT 发送失败安全）。
 *
 * <p>真 Kafka（禁 mock broker）：①持续失败达 {@code max-attempts}（=3）-> record 落死信 topic；
 * ②重试内 offset 不推进（mid-retry 断言）、末次成功不触发 DLT；③DLT 保留原 payload + 原 header + 失败原因 header，且恰好 1 条；
 * ④正常消费不触发 DLT；⑥DLT 后 offset 推进、不无限重投（{@code commitRecovered=true} 钉死）；
 * DLT 发送失败（DLT topic 缺失）-> 原 offset 保持未提交、record 重投不丢。
 *
 * <p><b>review followup#3</b>：仅设 {@code orion.kafka.bootstrap-servers}（不设 {@code spring.kafka.*}）--consumer + DLT producer
 * （自建，{@code buildDltKafkaTemplate}）+ admin 同走 orion 地址，覆盖 orion/spring 分叉（DLT 不走 spring 默认/他集群）。
 * error handler 自建 DLT producer（不依赖外部 KafkaTemplate bean），故 TestApp 不提供 KafkaTemplate。
 * {@code autoCreate=false}（默认），业务 + DLT topic 经 AdminClient 预建（autoCreate=true 由 {@code KafkaTopicProvisionerIT} 验收⑤）。
 */
@SpringBootTest(classes = KafkaDltRecoveryIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class KafkaDltRecoveryIT {

    private static final String GROUP = "k4-dlt-recovery";
    private static final int MAX_ATTEMPTS = 3;
    private static final long RETRY_INTERVAL_MS = 500; // 可观测重试窗口（mid-retry offset 断言）
    private static final String DLT_SUFFIX = ".dlt";
    private static final String NORMAL_TOPIC = "k4.normal";
    private static final String POISON_TOPIC = "k4.poison";
    private static final String RECOVER_TOPIC = "k4.recover";
    private static final String PURE_POISON_TOPIC = "k4.pure.poison";
    private static final String PURE_EVENT_TYPE = "k4.pure-domain";
    private static final String NO_DLT_TOPIC = "k4.nodlt"; // DLT topic 故意不预建（DLT 发送失败安全用例）
    private static final Set<String> TOPICS = Set.of(
            NORMAL_TOPIC, POISON_TOPIC, RECOVER_TOPIC, PURE_POISON_TOPIC, NO_DLT_TOPIC);
    private static final Set<String> DLT_TOPICS = Set.of(
            NORMAL_TOPIC + DLT_SUFFIX,
            POISON_TOPIC + DLT_SUFFIX,
            RECOVER_TOPIC + DLT_SUFFIX,
            PURE_POISON_TOPIC + DLT_SUFFIX); // 不含 NO_DLT_TOPIC.dlt
    private static final EventJsonCodec ENVELOPE_CODEC = new GsonEventJsonCodec();

    @Container
    static final KafkaContainer KAFKA = KafkaContainerFixture.newContainer();

    static {
        KAFKA.start();
        createTopics();
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        // review followup#3：仅设 orion.kafka.bootstrap-servers（不设 spring.kafka.*）-> consumer + DLT producer + admin 同走 orion
        registry.add("orion.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("orion.kafka.consumer-group", () -> GROUP);
        registry.add("orion.kafka.max-attempts", () -> MAX_ATTEMPTS);
        registry.add("orion.kafka.retry-interval-ms", () -> RETRY_INTERVAL_MS);
        // review followup#4：DLT producer max.block.ms 小值（默认 60s）--DLT 发送到缺失 topic 的 metadata 阻塞受此控，
        // 非 recoverer 的 waitForSendResultTimeout（5s 仅在 send() 返回 future 后生效）。直接经 orion.kafka.dlt-max-block-ms
        // 设 DLT producer 配置（非 spring.kafka.producer.max-block-ms 绑定），使失败路径确定。
        registry.add("orion.kafka.dlt-max-block-ms", () -> "2000");
        // dlt-enabled 默认 true（error handler 自建 DLT producer，不依赖 KafkaTemplate bean）
    }

    @SpringBootConfiguration
    @EnableConfigurationProperties(KafkaEventBusProperties.class)
    @ImportAutoConfiguration(KafkaConsumerAutoConfig.class)
    static class TestApp {

        @Bean
        EventJsonCodec eventJsonCodec() {
            DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();
            registry.register(PURE_EVENT_TYPE, 1, PureDltEvent.class);
            return new GsonEventJsonCodec(null, registry);
        }

        @Bean
        IntegrationEventTopicProvider topicProvider() {
            return () -> TOPICS;
        }

        @Bean
        IntegrationEventTypeResolver typeResolver() {
            return topic -> !PURE_POISON_TOPIC.equals(topic) && TOPICS.contains(topic)
                    ? DltEvent.class : null;
        }

        @Bean
        DuplicateRejectingRepository receivedEventRepository() {
            return new DuplicateRejectingRepository();
        }

        @Bean
        CountingHandler countingHandler() {
            return new CountingHandler();
        }

        @Bean
        ReceivedEventConsumer receivedEventConsumer(
                DuplicateRejectingRepository repository,
                CountingHandler handler) {
            ReceivedEventHandlerInvoker invoker = new ReceivedEventHandlerInvoker(
                    repository, new EventHandlerRegistry(), GROUP);
            invoker.registerHandler(handler);
            return envelope -> {
                String name = envelope.payload() instanceof DltEvent event
                        ? event.name : envelope.payload().getId();
                // review followup#2#5：② 测试用 latch 卡住第 2 次 attempt（确定性断言 mid-retry offset，去时序竞争）
                if (handler.attempts(name) >= 1) {
                    handler.signalSubsequentEntered();
                    handler.awaitRetryGate();
                }
                handler.recordAttempt(name);
                if (handler.shouldFail(name)) {
                    throw new IllegalStateException("test-induced failure: " + name);
                }
                invoker.consume(envelope);
            };
        }

        /**
         * review followup#4：覆盖 Orion kafkaErrorHandler（@ConditionalOnMissingBean 让位），复用生产 {@code buildErrorHandler}
         * + 记录 {@link RetryListener#recoveryFailed} 作 DLT 发送失败的<b>明确信号</b>（非定时猜测）。
         */
        @Bean
        CommonErrorHandler kafkaErrorHandler(
                @Qualifier("orionDltProducerHolder") KafkaDltProducerHolder holder,
                KafkaEventBusProperties properties,
                CountingHandler handler) {
            DefaultErrorHandler eh = KafkaConsumerAutoConfig.buildErrorHandler(holder.getKafkaTemplate(), properties);
            eh.setRetryListeners(new RetryListener() {
                @Override
                public void failedDelivery(ConsumerRecord<?, ?> record, Exception ex, int deliveryAttempt) { }

                @Override
                public void recoveryFailed(ConsumerRecord<?, ?> record, Exception ex, Exception recoveryEx) {
                    handler.recordRecoveryFailure();
                }
            });
            return eh;
        }
    }

    @Autowired
    private CountingHandler handler;

    // ---------- ①③⑥ 持续失败 -> DLT（原 payload + 原 header + 失败 header），恰好 1 条，offset 推进 ----------
    @Test
    void persistentFailureSendsRecordToDltWithPayloadAndHeadersAndAdvancesOffset() throws Exception {
        String name = "poison-" + UUID.randomUUID();
        handler.fail(name);
        String envelope = envelope(new DltEvent(name));
        // review followup#3/③：发送带原 header（traceId）的 record，验证 DLT 保留原 header（不触发 versioned 路径，免 EventTypeRegistry）
        String traceId = "trace-" + name;
        RecordMetadata metadata = sendWithHeader(POISON_TOPIC, envelope, traceId);

        // ① 持续失败达 max-attempts 后落 DLT
        Awaitility.await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(handler.attempts(name)).isEqualTo(MAX_ATTEMPTS));
        // ⑥ DLT 后 offset 推进（commitRecovered=true），不无限重投
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(committedOffset(POISON_TOPIC))
                        .isGreaterThan(metadata.offset()));

        List<ConsumerRecord<String, String>> dltRecords = consumeAll(POISON_TOPIC + DLT_SUFFIX, Duration.ofSeconds(5));
        // ⑥ DLT 恰好 1 条（不无限重投）
        assertThat(dltRecords).as("⑥ DLT 恰好 1 条").hasSize(1);
        ConsumerRecord<String, String> dlt = dltRecords.get(0);
        // ③ DLT 保留原 payload
        assertThat(dlt.value()).isEqualTo(envelope);
        // ③ DLT 保留原 header（traceId）
        Header eventType = dlt.headers().lastHeader("traceId");
        assertThat(eventType).as("③ DLT 保留原 traceId header").isNotNull();
        assertThat(new String(eventType.value(), StandardCharsets.UTF_8)).isEqualTo(traceId);
        // ③ DLT 含失败原因 header（exception 类）
        boolean hasFailureHeader = false;
        for (Header h : dlt.headers()) {
            if (h.key().contains("exception") && h.value() != null
                    && new String(h.value(), StandardCharsets.UTF_8).contains("IllegalStateException")) {
                hasFailureHeader = true;
                break;
            }
        }
        assertThat(hasFailureHeader).as("③ DLT 含失败原因 header（IllegalStateException）").isTrue();
        // ⑥ 不无限重投：attempts 稳定在 max-attempts
        assertThat(handler.attempts(name)).as("⑥ 不无限重投").isEqualTo(MAX_ATTEMPTS);
    }

    @Test
    void headerlessCanonicalPureDomainFailureRetriesThenReachesDlt() throws Exception {
        String eventId = "pure-poison-" + UUID.randomUUID();
        handler.fail(eventId);
        String envelope = canonicalEnvelope(eventId);
        RecordMetadata metadata = send(PURE_POISON_TOPIC, envelope);

        Awaitility.await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(handler.attempts(eventId)).isEqualTo(MAX_ATTEMPTS));
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(committedOffset(PURE_POISON_TOPIC))
                        .isGreaterThan(metadata.offset()));

        assertThat(consumeAll(PURE_POISON_TOPIC + DLT_SUFFIX, Duration.ofSeconds(5)))
                .singleElement()
                .extracting(ConsumerRecord::value)
                .isEqualTo(envelope);
    }

    // ---------- ② 重试内 offset 不推进（mid-retry 断言，latch 去时序竞争）；末次成功不触发 DLT ----------
    @Test
    void withinRetryLimitOffsetNotAdvancedDuringRetriesThenSucceedsWithoutDlt() throws Exception {
        String name = "recover-" + UUID.randomUUID();
        // 失败前 maxAttempts-1 次，第 maxAttempts 次成功 -> 重试机制生效、不触发 DLT
        handler.failFirst(name, MAX_ATTEMPTS - 1);
        // review followup#2#5：latch 卡住第 2 次 attempt，确定性断言 mid-retry offset（慢 CI 不再偶发）
        handler.holdSubsequentAttempts();
        RecordMetadata metadata = send(RECOVER_TOPIC, envelope(new DltEvent(name)));

        // 首次失败后，第 2 次 attempt 进入 gate 被卡住 -> 此时 offset 必未推进（无时序竞争）
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(handler.isSubsequentAttemptEntered())
                        .as("第 2 次 attempt 已进入 gate 被卡住").isTrue());
        assertThat(committedOffset(RECOVER_TOPIC)).as("② 重试内 offset 不推进")
                .isLessThanOrEqualTo(metadata.offset());

        // 放行 -> 第 2 次失败、第 maxAttempts 次成功 -> ack -> offset 推进
        handler.releaseSubsequentAttempts();
        Awaitility.await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(handler.attempts(name)).isEqualTo(MAX_ATTEMPTS));
        assertThat(handler.successes(name)).as("末次成功后 handler.successes==1").isEqualTo(1);
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(committedOffset(RECOVER_TOPIC))
                        .isGreaterThan(metadata.offset()));

        // 不触发 DLT：RECOVER DLT topic 无消息
        assertThat(consumeAll(RECOVER_TOPIC + DLT_SUFFIX, Duration.ofSeconds(2)))
                .as("② 重试内成功不应触发 DLT").isEmpty();
    }

    // ---------- ④ 正常消费不触发 DLT ----------
    @Test
    void successfulConsumptionDoesNotTriggerDlt() throws Exception {
        String name = "normal-" + UUID.randomUUID();
        send(NORMAL_TOPIC, envelope(new DltEvent(name)));

        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(handler.successes(name)).isEqualTo(1));

        assertThat(consumeAll(NORMAL_TOPIC + DLT_SUFFIX, Duration.ofSeconds(2)))
                .as("④ 正常消费不应触发 DLT").isEmpty();
    }

    // ---------- DLT 发送失败（DLT topic 缺失）-> 原 offset 稳定未提交、record 不丢（不静默 recover）----------
    @Test
    void dltTopicMissingKeepsOffsetUncommittedAndRecordNotLost() throws Exception {
        String name = "nodlt-" + UUID.randomUUID();
        handler.fail(name);
        RecordMetadata metadata = send(NO_DLT_TOPIC, envelope(new DltEvent(name)));

        // record 经 max-attempts 重试后，DLT 发送（target topic 缺失）触发
        Awaitility.await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(handler.attempts(name)).isGreaterThanOrEqualTo(MAX_ATTEMPTS));

        // review followup#4：等待<b>明确的 recovery-failure 信号</b>（RetryListener.recoveryFailed），
        // 非 max-block-ms 定时猜测。max-block-ms=2s 使 send() metadata 阻塞确定地快速失败 ->
        // verifySendResult(future=null) 抛 KafkaException -> FailedRecordTracker.recovered 调 recoveryFailed。
        Awaitility.await().atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> assertThat(handler.recoveryFailures())
                        .as("DLT 发送失败触发 recoveryFailed 明确信号").isGreaterThanOrEqualTo(1));

        // recovery-failure 已触发 -> 不 commitRecovered。稳定窗口断言 offset 未推进（record 不丢，不静默 recover）。
        // 若配置失效（静默吞 -> commitRecovered 推进 offset = 静默丢失），recoveryFailed 不触发 + offset 推进 ->
        // 上一步 await 超时（信号缺失）检测出。此处再断言 offset<=sentOffset 终态。
        Awaitility.await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(8))
                .untilAsserted(() -> assertThat(committedOffset(NO_DLT_TOPIC))
                        .as("recovery-failure 后 offset 稳定未提交（record 不丢）")
                        .isLessThanOrEqualTo(metadata.offset()));

        // DLT topic 未被创建（发送未成功；broker auto-create 已关，recoverer 不自建）
        assertThat(listTopics()).as("DLT topic 缺失未被创建").doesNotContain(NO_DLT_TOPIC + DLT_SUFFIX);
        // 行为注记：DLT 发送失败后 consumer 停滞于该 record（attempts 稳定 max-attempts，无 in-session 重投），
        // offset 保持未提交 -> record 保留于 topic，重启再投（不丢）。spring-kafka DefaultErrorHandler 在 recovery
        // failure 下不 in-session 重投（非 resetStateOnRecoveryFailure 可控），停滞+uncommitted 即安全语义。
    }

    private static void createTopics() {
        Properties properties = new Properties();
        properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (AdminClient admin = AdminClient.create(properties)) {
            List<NewTopic> topics = new ArrayList<>();
            TOPICS.forEach(t -> topics.add(new NewTopic(t, 1, (short) 1)));
            DLT_TOPICS.forEach(t -> topics.add(new NewTopic(t, 1, (short) 1))); // 不含 NO_DLT_TOPIC.dlt
            admin.createTopics(topics).all().get();
        } catch (Exception exception) {
            throw new IllegalStateException("无法创建 K4 Kafka 测试 topic", exception);
        }
    }

    private static RecordMetadata send(String topic, String envelope) throws Exception {
        return sendWithHeader(topic, envelope, null);
    }

    private static RecordMetadata sendWithHeader(String topic, String envelope, String traceId) throws Exception {
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.ACKS_CONFIG, "all");
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(properties)) {
            ProducerRecord<String, String> record = new ProducerRecord<>(topic, null, "aggregate-1", envelope);
            if (traceId != null) {
                // 自定义 header（非 eventType/schemaVersion，不触发 deserializer versioned 路径），验证 DLT 保留原 header
                record.headers().add("traceId", traceId.getBytes(StandardCharsets.UTF_8));
            }
            return producer.send(record).get();
        }
    }

    private static String envelope(DltEvent event) {
        return "{\"eventId\":\"" + event.getId() + "\",\"timestamp\":\""
                + event.getRaisedAt() + "\",\"payload\":" + ENVELOPE_CODEC.encode(event) + "}";
    }

    private static String canonicalEnvelope(String eventId) {
        return "{\"eventId\":\"" + eventId + "\","
                + "\"timestamp\":\"2026-08-01T01:02:03Z\","
                + "\"eventType\":\"" + PURE_EVENT_TYPE + "\",\"schemaVersion\":1,"
                + "\"topic\":\"" + PURE_POISON_TOPIC + "\",\"partitionKey\":\"aggregate-1\","
                + "\"originConsumerId\":\"origin-A\","
                + "\"payload\":{\"id\":\"" + eventId + "\","
                + "\"raisedAt\":\"2026-08-01T01:02:03Z\"}}";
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

    private static java.util.Set<String> listTopics() throws Exception {
        Properties properties = new Properties();
        properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (AdminClient admin = AdminClient.create(properties)) {
            return admin.listTopics().names().get();
        }
    }

    /** 消费 topic 分区 0 的全部消息（seek-to-beginning，poll 至无新消息）；用于 DLT 计数 / 空断言。 */
    private static List<ConsumerRecord<String, String>> consumeAll(String topic, Duration idleTimeout) {
        Properties properties = new Properties();
        properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, "k4-dlt-reader-" + UUID.randomUUID());
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        TopicPartition partition = new TopicPartition(topic, 0);
        List<ConsumerRecord<String, String>> all = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            consumer.assign(List.of(partition));
            consumer.seekToBeginning(List.of(partition));
            long deadline = System.currentTimeMillis() + idleTimeout.toMillis() + 2000;
            long lastReceived = System.currentTimeMillis();
            while (System.currentTimeMillis() < deadline && System.currentTimeMillis() - lastReceived < idleTimeout.toMillis()) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                if (!records.isEmpty()) {
                    records.forEach(all::add);
                    lastReceived = System.currentTimeMillis();
                }
            }
            return all;
        }
    }

    static final class DuplicateRejectingRepository implements ReceivedEventRepository {
        private final Set<String> received = ConcurrentHashMap.newKeySet();

        @Override
        public void save(
                com.orion.api.event.data.EventData<? extends com.orion.api.event.DomainEvent> eventData,
                String consumerId) {
            if (!received.add(consumerId + "::" + eventData.getEventId())) {
                throw new DataIntegrityViolationException("duplicate received event");
            }
        }

        @Override
        public boolean exists(String consumerId, String eventId) {
            return received.contains(consumerId + "::" + eventId);
        }
    }

    static final class CountingHandler implements DomainEventHandler<DltEvent> {
        private final Map<String, AtomicInteger> attempts = new ConcurrentHashMap<>();
        private final Map<String, AtomicInteger> successes = new ConcurrentHashMap<>();
        private final Set<String> permanentFailures = ConcurrentHashMap.newKeySet();
        private final Map<String, Integer> failFirst = new ConcurrentHashMap<>();
        private final AtomicInteger recoveryFailures = new AtomicInteger();

        void recordRecoveryFailure() {
            recoveryFailures.incrementAndGet();
        }

        int recoveryFailures() {
            return recoveryFailures.get();
        }

        void recordAttempt(String name) {
            attempts.computeIfAbsent(name, ignored -> new AtomicInteger()).incrementAndGet();
        }

        void fail(String name) {
            permanentFailures.add(name);
        }

        void failFirst(String name, int n) {
            failFirst.put(name, n);
        }

        // review followup#2#5：latch 卡住第 2 次 attempt（确定性断言 mid-retry offset）
        private volatile CountDownLatch retryGate;
        private volatile CountDownLatch subsequentEntered;

        void holdSubsequentAttempts() {
            retryGate = new CountDownLatch(1);
            subsequentEntered = new CountDownLatch(1);
        }

        void releaseSubsequentAttempts() {
            CountDownLatch gate = retryGate;
            if (gate != null) {
                gate.countDown();
            }
        }

        boolean isSubsequentAttemptEntered() {
            CountDownLatch entered = subsequentEntered;
            return entered != null && entered.getCount() == 0;
        }

        void signalSubsequentEntered() {
            CountDownLatch entered = subsequentEntered;
            if (entered != null) {
                entered.countDown();
            }
        }

        void awaitRetryGate() {
            CountDownLatch gate = retryGate;
            if (gate != null) {
                try {
                    gate.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        boolean shouldFail(String name) {
            Integer n = failFirst.get(name);
            if (n != null) {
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

    public static final class PureDltEvent implements com.orion.api.event.DomainEvent {
        private String id;
        private java.time.Instant raisedAt;

        public PureDltEvent() {
        }

        @Override public String getId() { return id; }
        @Override public java.time.Instant getRaisedAt() { return raisedAt; }
    }
}
