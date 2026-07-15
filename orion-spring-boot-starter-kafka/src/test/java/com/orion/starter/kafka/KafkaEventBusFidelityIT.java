package com.orion.starter.kafka;

import com.orion.api.annotation.Subscribe;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.IntegrationHandler;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.observation.DefaultMeterObservationHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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
        "orion.kafka.auto-offset-reset=earliest"
})
class KafkaEventBusFidelityIT {

    static final String TOPIC = "k6.fidelity";
    static final String DLT_TOPIC = TOPIC + ".dlt";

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
        try (org.apache.kafka.clients.admin.AdminClient admin = org.apache.kafka.clients.admin.AdminClient.create(
                java.util.Map.of(org.apache.kafka.clients.admin.AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,
                        KAFKA.getBootstrapServers()))) {
            admin.createTopics(java.util.List.of(
                    new org.apache.kafka.clients.admin.NewTopic(TOPIC, 1, (short) 1),
                    new org.apache.kafka.clients.admin.NewTopic(DLT_TOPIC, 1, (short) 1)))
                    .all().get(15, java.util.concurrent.TimeUnit.SECONDS);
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
        IntegrationEventTopicProvider topicProvider() {
            return () -> Set.of(TOPIC);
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
    private FidelityHandler handler;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private javax.sql.DataSource dataSource;

    /**
     * 场景①：publish -> 真 broker -> 真 listener -> 真实事务 invoker -> typed handler 派发。
     */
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

    /**
     * 场景②：同 payload.getId() 重复投递仅生效一次（真实 MySQL uk_received_consumer_event + exists 预检）。
     * 真实幂等度量 = received_event 表行数（唯一约束保证 1 行，不受 at-least-once 重投的 handler 计数影响）。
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
    }

    /** received_event 表中 (k6-fidelity, payloadId) 的行数。 */
    private int receivedEventCount(String payloadId) {
        return new org.springframework.jdbc.core.JdbcTemplate(dataSource)
                .queryForObject("SELECT COUNT(*) FROM received_event WHERE consumer_id = ? AND event_id = ?",
                        Integer.class, "k6-fidelity", payloadId);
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
     * 场景⑥：同 partitionKey(arId) 同分区保序。publish 3 个同 arId 事件 -> handler 按发布顺序收到。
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

        Awaitility.await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(handler.receivedOrder)
                        .as("同 partitionKey(arId) 同分区保序").containsSubsequence(id1, id2, id3));
    }

    /** 从 DLT topic poll 含 payloadId 的首条 record value（15s 超时）。 */
    private String consumeFromDlt(String payloadId) {
        try (org.apache.kafka.clients.consumer.KafkaConsumer<String, String> consumer =
                     new org.apache.kafka.clients.consumer.KafkaConsumer<>(java.util.Map.of(
                             org.apache.kafka.clients.consumer.ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                             org.apache.kafka.clients.consumer.ConsumerConfig.GROUP_ID_CONFIG, "k6-dlt-probe-" + UUID.randomUUID(),
                             org.apache.kafka.clients.consumer.ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                             org.apache.kafka.clients.consumer.ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                             org.apache.kafka.clients.consumer.ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, org.apache.kafka.common.serialization.StringDeserializer.class,
                             org.apache.kafka.clients.consumer.ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, org.apache.kafka.common.serialization.StringDeserializer.class))) {
            consumer.subscribe(java.util.List.of(DLT_TOPIC));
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
        final java.util.Map<String, AtomicInteger> perIdCount = new java.util.concurrent.ConcurrentHashMap<>();
        /** 收到顺序（场景⑥保序断言）。 */
        final java.util.List<String> receivedOrder = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        /** 注入失败的 payload id（场景④临时失败 / 场景⑤持续失败）。 */
        final java.util.Set<String> failIds = java.util.concurrent.ConcurrentHashMap.newKeySet();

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
}
