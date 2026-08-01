package com.orion.starter.kafka;

import com.orion.api.annotation.Subscribe;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.IntegrationHandler;
import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.event.bus.EventBus;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.receive.EventTopicProvider;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.starter.kafka.u2e2e.U2KafkaDistributedEvent;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.observation.DefaultMeterObservationHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K6 Kafka Fidelity IT：经生产自动发现（{@code AutoConfiguration.imports}）装配 Boot {@code KafkaTemplate}、
 * Kafka consumer/DLT/admin、{@code orion-spring-boot-starter-jpa} 的真实事务 {@link IntegrationEventHandlerInvoker} +
 * 真实 {@code JpaReceivedEventRepository}，Testcontainers Kafka+MySQL 双容器端到端验证 6 场景 + observation 指标。
 *
 * <p>Redis-free（starter-kafka 模块自带 Testcontainers）：K5 双 broker 守卫使同时含 Redis/Kafka adapter 的
 * orion-integration-test 无法启动 Kafka @SpringBootTest，故本 IT 在聚合壳模块跑（guard 强制）。
 *
 * <p>验收②：不手工 @Import adapter 组件、不手工 @EntityScan、不手工 new invoker--全经生产 imports 自动发现。
 *
 * <p>TOPIC 为 {@value #FIDELITY_PARTITIONS} 分区：场景⑥据此实证 partitionKey 路由（同 key 落同分区），
 * 非单分区巧合；其余场景单事件/同 key 重复不受影响。
 */
@SpringBootTest(classes = KafkaEventBusFidelityIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "orion.kafka.consumer-group=k6-fidelity",
        "orion.kafka.dlt-enabled=true",
        "orion.kafka.max-attempts=3",
        "orion.kafka.retry-interval-ms=1000",
        "orion.kafka.auto-offset-reset=earliest",
        "orion.event.scan-packages=com.orion.starter.kafka.u2e2e",
        "orion.outbox.scheduler.enabled=false"
})
class KafkaEventBusFidelityIT {

    static final int FIDELITY_PARTITIONS = 3;
    static final String TOPIC = "k6.fidelity";
    static final String DLT_TOPIC = TOPIC + ".dlt";
    static final String PURE_TOPIC = "k6.fidelity.pure";
    static final String PURE_DLT_TOPIC = PURE_TOPIC + ".dlt";
    static final String PURE_EVENT_TYPE = "k6.fidelity.pure-domain";
    static final String U2_OUTBOX_TOPIC = "u2.e2e.kafka.distributed";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4.0"))
            .withDatabaseName("orion_it").withUsername("orion").withPassword("orion");

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer(
            DockerImageName.parse("apache/kafka-native:3.8.0"))
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    static {
        KAFKA.start();
        createTopics();
    }

    private static void createTopics() {
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(
                    new NewTopic(TOPIC, FIDELITY_PARTITIONS, (short) 1),
                    new NewTopic(DLT_TOPIC, 1, (short) 1),
                    new NewTopic(PURE_TOPIC, FIDELITY_PARTITIONS, (short) 1),
                    new NewTopic(PURE_DLT_TOPIC, 1, (short) 1),
                    new NewTopic(U2_OUTBOX_TOPIC, 1, (short) 1)))
                    .all().get(15, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @DynamicPropertySource
    static void kafka(DynamicPropertyRegistry registry) {
        // orion.kafka.* 供 consumer/DLT/admin；spring.kafka.* 供 publisher（Boot KafkaTemplate）。
        // 注意：KafkaBootstrapHarmonizer 是 EnvironmentPostProcessor，先于 @DynamicPropertySource 求值，
        // 无法把 orion.kafka.bootstrap-servers 复制到 spring.kafka.*（生产 application.properties 无此问题），
        // 故测试显式设两者。
        registry.add("orion.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    /** 生产自动发现：TestApp 仅提供测试 fixture + observation beans，auto-config 经 @EnableAutoConfiguration + imports 自装配全链路。 */
    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {

        @Bean
        @Primary
        EventTopicProvider topicProvider() {
            return () -> Set.of(TOPIC, PURE_TOPIC, U2_OUTBOX_TOPIC);
        }

        @Bean
        @Primary
        IntegrationEventTypeResolver typeResolver() {
            return topic -> TOPIC.equals(topic) ? FidelityEvent.class : null;
        }

        @Bean
        FidelityHandler fidelityHandler(IntegrationEventHandlerInvoker invoker) {
            FidelityHandler handler = new FidelityHandler();
            invoker.registerHandler(handler);
            return handler;
        }

        @Bean
        PureCanonicalHandler pureCanonicalHandler() {
            return new PureCanonicalHandler();
        }

        @Bean
        U2OutboxSiblingHandler u2OutboxSiblingHandler() {
            return new U2OutboxSiblingHandler();
        }

        @Bean
        SmartInitializingSingleton pureCanonicalEventRegistration(EventTypeRegistry registry) {
            return () -> registry.register(PURE_EVENT_TYPE, 1, PureCanonicalEvent.class);
        }

        /** 2.1-K6 D4 observation：SimpleMeterRegistry + ObservationRegistry + DefaultMeterObservationHandler。 */
        @Bean
        SimpleMeterRegistry simpleMeterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        ObservationRegistry observationRegistry(SimpleMeterRegistry meterRegistry) {
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig().observationHandler(new DefaultMeterObservationHandler(meterRegistry));
            return registry;
        }
    }

    @Autowired
    private IntegrationEventBus eventBus;

    @Autowired
    private EventBus durableEventBus;

    @Autowired
    private FidelityHandler handler;

    @Autowired
    private PureCanonicalHandler pureCanonicalHandler;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private javax.sql.DataSource dataSource;

    @Autowired
    private OutboxEventRepository outboxRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private U2OutboxSiblingHandler u2OutboxSiblingHandler;

    /**
     * 场景①：publish -> 真 broker -> 真 listener -> 真实事务 invoker -> typed handler 派发。
     * 用 payload.getId()（每事件唯一）断言，避免跨测试共享 handler 计数的交错干扰。
     */
    @Test
    void scenario1_publishToRealBrokerDispatchesTypedHandler() throws Exception {
        FidelityEvent event = new FidelityEvent();
        String payloadId = event.getId();
        CompletableFuture<String> future = eventBus.publish(
                new FidelityEventData("k6-fid-" + UUID.randomUUID(), event));
        future.get(15, TimeUnit.SECONDS);
        assertThat(future).isCompleted();
        assertThat(future.join()).startsWith(TOPIC);

        Awaitility.await()
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(handler.countFor(payloadId))
                        .as("publish 经真 broker -> 真 listener -> 真实事务 invoker 派发到 typed handler")
                        .isGreaterThanOrEqualTo(1));
    }

    @Test
    void rawCanonicalDomainEventCommitsJpaReceiptBeforeKafkaOffset() throws Exception {
        String eventId = "k6-pure-" + UUID.randomUUID();
        String partitionKey = "aggregate-" + UUID.randomUUID();
        PureCanonicalHandler.Blocker blocker = pureCanonicalHandler.block(eventId);
        RecordMetadata metadata = sendRawCanonical(eventId, partitionKey);

        assertThat(blocker.entered.await(15, TimeUnit.SECONDS)).isTrue();
        try {
            assertThat(receivedEventCount(eventId))
                    .as("handler 阻塞时 receipt 仍在事务内，对外不可见")
                    .isZero();
            assertThat(committedOffset(PURE_TOPIC, metadata.partition()))
                    .as("handler/receipt 事务未完成前不得提交 Kafka offset")
                    .isLessThanOrEqualTo(metadata.offset());
        } finally {
            blocker.release.countDown();
        }
        Awaitility.await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(receivedEventCount(eventId)).isEqualTo(1));
        Awaitility.await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(committedOffset(PURE_TOPIC, metadata.partition()))
                        .isGreaterThan(metadata.offset()));

        assertThat(pureCanonicalHandler.countFor(eventId)).isEqualTo(1);
    }

    /**
     * U2 真实链路：纯 API {@link DomainEvent} 进入当前事务的 durable outbox 计划；commit 后仅按已持久化
     * Kafka 快照发送，producer ack 后 outbox 成功，再由真 listener 以 receipt 保护消费并提交 offset。
     */
    @Test
    void u2OutboxPublishedPureDomainEventReceivesKafkaAckOffsetAndJpaReceipt() throws Exception {
        String eventId = "u2-kafka-" + UUID.randomUUID();
        U2KafkaDistributedEvent event = new U2KafkaDistributedEvent(
                eventId, "aggregate-" + eventId, Instant.now(), "accepted");

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> durableEventBus.publish(event));

        Awaitility.await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> {
                    OutboxEvent row = outboxRepository.findByEventIdAndChannel(eventId, Channel.DISTRIBUTED);
                    assertThat(row).isNotNull();
                    assertThat(row.getState())
                            .as("Kafka producer broker acknowledgement 后 outbox 才能推进为 SUCCEED")
                            .isEqualTo(EventState.SUCCEED);
                    assertThat(row.getTransportTarget()).isEqualTo("kafka");
                    assertThat(row.getTopic()).isEqualTo(U2_OUTBOX_TOPIC);
                    assertThat(u2OutboxSiblingHandler.countFor(eventId))
                            .as("真 Kafka listener 对纯 DomainEvent 完成 typed sibling dispatch")
                            .isEqualTo(1);
                    assertThat(u2OutboxSiblingHandler.statusFor(eventId)).isEqualTo("accepted");
                    assertThat(receivedEventCount(eventId))
                            .as("listener 完成事务 receipt，消费幂等键持久化")
                            .isEqualTo(1);
                    assertThat(committedOffset(U2_OUTBOX_TOPIC, 0))
                            .as("receipt 提交后才允许 Kafka consumer offset 前进")
                            .isGreaterThanOrEqualTo(1L);
                });
    }

    /**
     * 场景②：同 payload.getId() 重复投递仅生效一次（真实 MySQL uk_received_consumer_event + exists 预检）+ D2 ACK 行为。
     * <p>真实幂等度量 = received_event 表行数（唯一约束保证 1 行，不受 at-least-once 重投的 handler 计数影响）。
     * <p>D2 ACK 区分断言：重复消息经 exists 预检正常 ACK，不触发 URE 重试/落 DLT。无 exists 预检时重复 -> save 冲突 ->
     * rollback-only -> 提交抛 URE -> DefaultErrorHandler 重试 max-attempts 次 -> 落 DLT（~max-attempts×retry-interval 后）。
     * row==1 在有无修复下均成立（约束保证），不足以区分；「重复 payloadId 不落 DLT」是 D2 ACK 的端到端区分断言。
     */
    @Test
    void scenario2_duplicatePayloadIdConsumedOnceViaRealMysqlUniqueConstraint() throws Exception {
        FidelityEvent event = new FidelityEvent();
        String payloadId = event.getId();
        FidelityEventData data = new FidelityEventData("k6-fid2-" + UUID.randomUUID(), event);
        eventBus.publish(data).get(15, TimeUnit.SECONDS);
        eventBus.publish(data).get(15, TimeUnit.SECONDS); // duplicate（同 payload.getId()）

        Awaitility.await()
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(receivedEventCount(payloadId))
                        .as("同 payload.getId() 重复投递经真实 MySQL uk_received_consumer_event 唯一约束仅落 1 行")
                        .isEqualTo(1));

        // D2 ACK：重复 payloadId 在 retry-DLT 危险窗口内不落 DLT（> max-attempts×retry-interval=3s + 余量）。
        // 无预检时 DLT 于 ~3s 出现 -> isFalse 失败；exists 预检下永不落 DLT -> isFalse 成立。
        assertThat(dltReachedWithin(payloadId, Duration.ofSeconds(6)))
                .as("D2 exists 预检：重复消息正常 ACK，不落 DLT（无预检时 3×URE 重试后落 DLT）")
                .isFalse();
    }

    /** received_event 表中 (k6-fidelity, payloadId) 的行数。 */
    private int receivedEventCount(String payloadId) {
        return new JdbcTemplate(dataSource)
                .queryForObject("SELECT COUNT(*) FROM received_event WHERE consumer_id = ? AND event_id = ?",
                        Integer.class, "k6-fidelity", payloadId);
    }

    private static RecordMetadata sendRawCanonical(String eventId, String partitionKey) throws Exception {
        String body = "{\"eventId\":\"" + eventId + "\","
                + "\"timestamp\":\"2026-08-01T01:02:03Z\","
                + "\"eventType\":\"" + PURE_EVENT_TYPE + "\",\"schemaVersion\":1,"
                + "\"topic\":\"" + PURE_TOPIC + "\","
                + "\"partitionKey\":\"" + partitionKey + "\","
                + "\"payload\":{\"id\":\"" + eventId + "\","
                + "\"raisedAt\":\"2026-08-01T01:02:03Z\"}}";
        Map<String, Object> config = Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.ACKS_CONFIG, "all");
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(config)) {
            return producer.send(new ProducerRecord<>(PURE_TOPIC, partitionKey, body))
                    .get(15, TimeUnit.SECONDS);
        }
    }

    private static long committedOffset(String topic, int partition) throws Exception {
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            Map<TopicPartition, OffsetAndMetadata> offsets = admin.listConsumerGroupOffsets("k6-fidelity")
                    .partitionsToOffsetAndMetadata().get(15, TimeUnit.SECONDS);
            OffsetAndMetadata offset = offsets.get(new TopicPartition(topic, partition));
            return offset == null ? -1L : offset.offset();
        }
    }

    /**
     * 场景⑤：handler 持续失败达 max-attempts=3 -> DLT（原 record + 失败 header），commitRecovered 推进 offset。
     */
    @Test
    void scenario5_persistentFailureSendsToDltAfterMaxAttempts() throws Exception {
        FidelityEvent event = new FidelityEvent();
        String payloadId = event.getId();
        handler.failIds.add(payloadId); // permanent failure
        eventBus.publish(new FidelityEventData("k6-fid5-" + UUID.randomUUID(), event)).get(15, TimeUnit.SECONDS);

        Awaitility.await()
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> assertThat(handler.countFor(payloadId))
                        .as("持续失败达 max-attempts=3 次重试后落 DLT").isEqualTo(3));

        String dltValue = consumeFromDlt(payloadId);
        assertThat(dltValue).as("DLT 收到原 record（含原 payload）").isNotNull();
    }

    /**
     * 场景④：handler 首次失败 -> 不 ACK（事务回滚）-> 重投 -> 切成功模式后重投成功。
     * 失败尝试的 save 回滚（无行），成功尝试的 save 提交（1 行）；handler 调用 >= 2（1 失败 + 1 成功）。
     */
    @Test
    void scenario4_handlerFailureNoCommitThenReplaySucceeds() throws Exception {
        FidelityEvent event = new FidelityEvent();
        String payloadId = event.getId();
        handler.failIds.add(payloadId);
        eventBus.publish(new FidelityEventData("k6-fid4-" + UUID.randomUUID(), event)).get(15, TimeUnit.SECONDS);

        Awaitility.await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(handler.countFor(payloadId))
                        .as("首次失败应被调用").isGreaterThanOrEqualTo(1));

        handler.failIds.remove(payloadId); // 切成功模式
        Awaitility.await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(handler.countFor(payloadId))
                        .as("重投后成功再调用").isGreaterThanOrEqualTo(2));

        Awaitility.await().atMost(Duration.ofSeconds(5)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(receivedEventCount(payloadId))
                        .as("失败尝试回滚（无行）+ 成功尝试提交（1 行）= 1 行").isEqualTo(1));
    }

    /**
     * 场景⑥：同 partitionKey(arId) 同分区保序 + partitionKey 路由实证。
     * <p>{@value #FIDELITY_PARTITIONS} 分区主题下，同 arId（=record key）的 3 条 record 必落同一分区（partitionKey 路由），
     * 并按偏移顺序派发。单分区巧合已被排除（3 分区下跨分区无序，同 key 保序 <=> 同分区）。
     */
    @Test
    void scenario6_samePartitionKeyPreservesOrder() throws Exception {
        String arId = "ar-" + UUID.randomUUID();
        FidelityEvent e1 = new FidelityEvent(); e1.setArId(arId);
        FidelityEvent e2 = new FidelityEvent(); e2.setArId(arId);
        FidelityEvent e3 = new FidelityEvent(); e3.setArId(arId);
        String id1 = e1.getId(), id2 = e2.getId(), id3 = e3.getId();
        eventBus.publish(new FidelityEventData(id1, e1)).get(15, TimeUnit.SECONDS);
        eventBus.publish(new FidelityEventData(id2, e2)).get(15, TimeUnit.SECONDS);
        eventBus.publish(new FidelityEventData(id3, e3)).get(15, TimeUnit.SECONDS);

        // 同 partitionKey(arId) -> 同 record key -> 同分区 -> 按偏移顺序派发
        Awaitility.await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(handler.receivedOrder)
                        .as("同 partitionKey(arId) 同分区保序").containsSubsequence(id1, id2, id3));

        // partitionKey 路由实证：同 arId 的 3 条 record 落同一分区（3 分区主题，非单分区巧合）
        assertThat(partitionsOfKey(arId))
                .as("同 partitionKey(arId) 的 3 条 record 落同一分区（partitionKey 路由实证）")
                .hasSize(1);
    }

    /** 从 DLT topic poll 含 payloadId 的首条 record value（15s 超时）。场景⑤用。 */
    private String consumeFromDlt(String payloadId) {
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "k6-dlt-probe-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of(DLT_TOPIC));
            long deadline = System.currentTimeMillis() + 15_000L;
            while (System.currentTimeMillis() < deadline) {
                var records = consumer.poll(Duration.ofMillis(500));
                for (var r : records) {
                    if (r.value() != null && r.value().contains(payloadId)) {
                        return r.value();
                    }
                }
            }
        }
        return null;
    }

    /**
     * 场景② D2 ACK 区分：DLT 中是否在 window 内出现含 payloadId 的 record。
     * <p>assign + seekToBeginning（DLT 单分区 0）避 subscribe 重平衡延迟，首轮 poll 即可读。window 须 > max-attempts×retry-interval。
     */
    private boolean dltReachedWithin(String payloadId, Duration window) {
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "k6-dlt-probe-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            TopicPartition dlt = new TopicPartition(DLT_TOPIC, 0);
            consumer.assign(List.of(dlt));
            consumer.seekToBeginning(List.of(dlt));
            long deadline = System.currentTimeMillis() + window.toMillis();
            while (System.currentTimeMillis() < deadline) {
                for (var r : consumer.poll(Duration.ofMillis(500))) {
                    if (r.value() != null && r.value().contains(payloadId)) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    /**
     * 场景⑥ partitionKey 路由实证：TOPIC 中 key=partitionKey 的 record 所落分区集合。同 key 应单一分区。
     * <p>assign 全部 {@value #FIDELITY_PARTITIONS} 分区 + seekToBeginning，读到 3 条匹配即止。
     */
    private Set<Integer> partitionsOfKey(String partitionKey) {
        Set<Integer> partitions = new HashSet<>();
        List<TopicPartition> parts = new ArrayList<>();
        for (int p = 0; p < FIDELITY_PARTITIONS; p++) {
            parts.add(new TopicPartition(TOPIC, p));
        }
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "k6-partition-probe-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.assign(parts);
            consumer.seekToBeginning(parts);
            int matched = 0;
            long deadline = System.currentTimeMillis() + 10_000L;
            while (System.currentTimeMillis() < deadline && matched < 3) {
                for (var r : consumer.poll(Duration.ofMillis(500))) {
                    if (partitionKey.equals(r.key())) {
                        partitions.add(r.partition());
                        matched++;
                    }
                }
            }
            return partitions;
        }
    }

    /**
     * 2.1-K6 D4 observation：真消费经 Path A 接线产出 spring.kafka.listener timer（非 NOOP）。
     */
    @Test
    void observation_producesSpringKafkaListenerTimer() throws Exception {
        String eventId = "k6-fid-obs-" + UUID.randomUUID();
        eventBus.publish(new FidelityEventData(eventId, new FidelityEvent())).get(15, TimeUnit.SECONDS);

        Awaitility.await()
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(meterRegistry.find("spring.kafka.listener").timer())
                        .as("spring.kafka.listener observation 经 DefaultMeterObservationHandler 落 SimpleMeterRegistry")
                        .isNotNull());
    }

    // ---------- fixtures ----------

    @Subscribe(TOPIC)
    public static class FidelityEvent extends IntegrationEvent {
        /** 聚合根 id（场景⑥ partitionKey，可设；默认 null 回退 event_id）。 */
        private String arId;

        @Override
        public String getArId() {
            return arId;
        }

        public void setArId(String arId) {
            this.arId = arId;
        }
    }

    public static class FidelityEventData implements IntegrationEventData<FidelityEvent> {
        private final String eventId;
        private final FidelityEvent payload;
        private final Instant timestamp = Instant.now();

        FidelityEventData(String eventId, FidelityEvent payload) {
            this.eventId = eventId;
            this.payload = payload;
        }

        @Override public String getEventId() { return eventId; }
        @Override public FidelityEvent getPayload() { return payload; }
        @Override public Instant getTimestamp() { return timestamp; }
        @Override public String getTopic() { return TOPIC; }
        @Override public Class<FidelityEvent> getType() { return FidelityEvent.class; }
    }

    public static class FidelityHandler implements IntegrationHandler<FidelityEvent> {
        /** payload id -> 调用次数（场景②幂等断言「仅一次」）。 */
        final Map<String, AtomicInteger> perIdCount = new ConcurrentHashMap<>();
        /** 收到顺序（场景⑥保序断言）。 */
        final List<String> receivedOrder = Collections.synchronizedList(new ArrayList<>());
        /** 注入失败的 payload id（场景④临时失败 / 场景⑤持续失败）。 */
        final Set<String> failIds = ConcurrentHashMap.newKeySet();

        @Override
        public void handle(FidelityEvent integrationEvent) {
            String id = integrationEvent.getId();
            receivedOrder.add(id);
            perIdCount.computeIfAbsent(id, k -> new AtomicInteger()).incrementAndGet();
            if (failIds.contains(id)) {
                throw new IllegalStateException("test-induced failure: " + id);
            }
        }

        int countFor(String id) {
            AtomicInteger c = perIdCount.get(id);
            return c == null ? 0 : c.get();
        }
    }

    public static class PureCanonicalEvent implements DomainEvent {
        private String id;
        private Instant raisedAt;

        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return raisedAt; }
    }

    public static class PureCanonicalHandler implements DomainEventHandler<PureCanonicalEvent> {
        private final Map<String, AtomicInteger> perIdCount = new ConcurrentHashMap<>();
        private final Map<String, Blocker> blockers = new ConcurrentHashMap<>();

        Blocker block(String eventId) {
            Blocker blocker = new Blocker();
            blockers.put(eventId, blocker);
            return blocker;
        }

        @Override
        public void handle(PureCanonicalEvent event) {
            Blocker blocker = blockers.remove(event.getId());
            if (blocker != null) {
                blocker.entered.countDown();
                try {
                    if (!blocker.release.await(15, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("timed out waiting to release canonical handler");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("canonical handler interrupted", interrupted);
                }
            }
            perIdCount.computeIfAbsent(event.getId(), ignored -> new AtomicInteger()).incrementAndGet();
        }

        int countFor(String eventId) {
            return perIdCount.getOrDefault(eventId, new AtomicInteger()).get();
        }

        static final class Blocker {
            private final CountDownLatch entered = new CountDownLatch(1);
            private final CountDownLatch release = new CountDownLatch(1);
        }
    }

    /** U2 Kafka sibling-service consumer fixture: shared neutral handler registry performs typed dispatch. */
    public static class U2OutboxSiblingHandler implements DomainEventHandler<U2KafkaDistributedEvent> {
        private final Map<String, AtomicInteger> perIdCount = new ConcurrentHashMap<>();
        private final Map<String, String> statusById = new ConcurrentHashMap<>();

        @Override
        public void handle(U2KafkaDistributedEvent event) {
            perIdCount.computeIfAbsent(event.getId(), ignored -> new AtomicInteger()).incrementAndGet();
            statusById.put(event.getId(), event.getStatus());
        }

        int countFor(String eventId) {
            return perIdCount.getOrDefault(eventId, new AtomicInteger()).get();
        }

        String statusFor(String eventId) {
            return statusById.get(eventId);
        }
    }
}
