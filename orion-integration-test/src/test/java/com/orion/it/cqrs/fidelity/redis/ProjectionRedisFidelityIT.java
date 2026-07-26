package com.orion.it.cqrs.fidelity.redis;

import com.orion.api.annotation.QueryHandler;
import com.orion.api.annotation.Subscribe;
import com.orion.api.command.Query;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.application.RequestHandler;
import com.orion.core.application.mediator.IMediator;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.outbox.OutboxEventFactory;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.kafka.KafkaEventBus;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.KafkaTopicAdminAutoConfig;
import com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig;
import com.orion.eventbus.redis.RedisStreamPendingRecoveryScheduler;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.it.fixture.RedisContainerFixture;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.config.OutboxJpaAutoConfig;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.projection.Projection;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.redisson.spring.starter.RedissonAutoConfigurationV2;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 2.1-C6c：Redis Stream 异步投影 Fidelity（S1–S6，唯一测试类）。
 *
 * <p>设计：{@code docs/superpowers/specs/2026-07-26-c6c-redis-projection-fidelity-design.md} §4。
 * 选择性加载：不加载 Kafka EventBus/Consumer AutoConfig（双 broker 守卫 bean 注册于
 * {@code OrionEventBusKafkaAutoConfig}，不加载即不实例化）；Redis 翼（发布 + 消费）经
 * {@code AutoConfiguration.imports} 全量发现自达。投影链（invoker / checkpoint store /
 * {@code AsyncProjectionRegistrar}）全部来自生产装配，<b>禁手写三关键 bean 替身</b>（C6b 红线）。
 *
 * <p>独立子包 {@code it.cqrs.fidelity.redis}：与 C6b {@code ProjectionFidelityIT} 分包，
 * 使 handler/实体扫描域（AutoConfigurationPackages）互不污染（C6b 的 Mongo QueryHandler
 * 在本 ctx 无 {@code MongoQueryExecutor} 会炸）。
 *
 * <p>过程口径：S1–S6 为既有能力（C3a/C3b/C5/P0-7）事后回归，豁免经 design §5 随 r1 批准。
 */
@SpringBootTest(classes = ProjectionRedisFidelityIT.TestApp.class)
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "spring.main.web-application-type=none",
        "spring.sql.init.mode=never",
        "orion.projection.enabled=true",
        "orion.event.consumer-id=c6c-fidelity",
        "orion.outbox.enabled=false",
        "orion.jpa.domain-repository=com.orion.it.cqrs.fidelity.redis.__no_domain__",
        "orion.redis.stream.consumer-group=c6c-fidelity",
        "orion.redis.stream.max-delivery-count=3",
        "orion.redis.stream.recovery.min-idle-time-ms=200",
        "orion.redis.stream.recovery.scan-interval-ms=300000"
})
@DisplayName("2.1-C6c：ProjectionRedisFidelityIT（S1–S6）")
class ProjectionRedisFidelityIT {

    static final String MAIN_TOPIC = "c6c.fidelity.redis";
    /** S4 专用：与主 TestApp consumer 隔离的停-投-续 topic/group（共用会被主 ctx 即时吃掉 backlog） */
    static final String S4_TOPIC = "c6c.fidelity.redis.resume";
    static final String S4_GROUP = "c6c-fidelity-resume";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Container
    static final GenericContainer<?> REDIS = RedisContainerFixture.newContainer();

    @DynamicPropertySource
    static void registerRedis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(RedisContainerFixture.REDIS_PORT));
    }

    @Autowired ApplicationContext ctx;
    @Autowired IntegrationEventBus eventBus;
    @Autowired IMediator mediator;
    @Autowired C6cRedisProjection projection;
    @Autowired C6cRedisReadRepository readRepo;
    @Autowired RedisStreamPendingRecoveryScheduler recoveryScheduler;
    @Autowired RedisStreamProperties streamProperties;
    @Autowired StringRedisTemplate redisTemplate;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager entityManager;

    // ---------- S6 ----------

    @Test
    @Order(0)
    @DisplayName("S6：无 Kafka 装配契约——双 broker 守卫不实例化")
    void s6_noKafkaAssemblyContract() {
        assertThat(ctx.getBeanNamesForType(KafkaEventBus.class))
                .as("Kafka 发布组件不得装配").isEmpty();
        assertThat(ctx.containsBean("kafkaBrokerExclusivityGuard"))
                .as("双 broker 守卫 bean 不得实例化（注册于被排除的 OrionEventBusKafkaAutoConfig）")
                .isFalse();
    }

    // ---------- S1 / S2 ----------

    @Test
    @Order(1)
    @DisplayName("S1：主链路——publish → 真容器 → 生产 invoker → 投影 → QueryHandler 读回 + checkpoint=RecordId")
    void s1_mainChainProjectsAndCheckpoints() {
        C6cRedisEvent payload = new C6cRedisEvent("s1-value");
        // 注意：publish future 的值 = envelope eventId（非 RecordId）；真实位点从 stream 尾部取
        eventBus.publish(new C6cRedisEventData("env-s1-" + payload.getId(), payload, Instant.now()))
                .join();
        String recordId = lastRecordId();

        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10))
                .pollInterval(java.time.Duration.ofMillis(200))
                .untilAsserted(() -> {
                    assertThat(projection.attempts(payload.getId()))
                            .as("投影应恰好执行一次").isEqualTo(1);
                    Optional<String> readBack = mediator.send(new C6cRedisRowQuery(payload.getId()));
                    assertThat(readBack)
                            .as("读侧经真实 IMediator+QueryHandler 命中读模型")
                            .isEqualTo(Optional.of("s1-value"));
                    assertThat(checkpointPosition("redis:" + mainStreamKey()))
                            .as("checkpoint 位点 = publish 返回的 RecordId（shard 带 redis: 前缀）")
                            .isEqualTo(recordId);
                });
    }

    @Test
    @Order(2)
    @DisplayName("S2：同 event 重投幂等——Projection.on 仅一次、读模型 1 行、checkpoint 不回退、无 PEL 残留")
    void s2_redeliveryIsIdempotent() throws Exception {
        C6cRedisEvent payload = new C6cRedisEvent("s2-value");
        String envelopeId = "env-s2-" + payload.getId();
        eventBus.publish(new C6cRedisEventData(envelopeId, payload, Instant.now())).join();

        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10))
                .pollInterval(java.time.Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(projection.attempts(payload.getId())).isEqualTo(1));
        String positionAfterFirst = checkpointPosition("redis:" + mainStreamKey());

        // 重投等价：同 envelope（同 eventId + 同 payload.getId()）二次 publish（Redis 无 broker 级去重）
        eventBus.publish(new C6cRedisEventData(envelopeId, payload, Instant.now())).join();
        Thread.sleep(1500);

        assertThat(projection.attempts(payload.getId()))
                .as("received_event 幂等挡住重复投影").isEqualTo(1);
        assertThat(readRepo.findById(payload.getId())).isPresent();
        String positionAfterSecond = checkpointPosition("redis:" + mainStreamKey());
        assertThat(positionAfterSecond)
                .as("checkpoint 不回退（单调守卫）").isNotNull();
        assertThat(comparableRecordId(positionAfterSecond))
                .isGreaterThanOrEqualTo(comparableRecordId(positionAfterFirst));
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5))
                .pollInterval(java.time.Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(pendingCount())
                        .as("重复消息也应被 ACK（fast-path 跳过后确认），无 PEL 残留").isZero());
    }

    // ---------- S3 ----------

    @Test
    @Order(3)
    @DisplayName("S3：投影失败不 ACK 保留 PEL、三写同滚；恢复重投后成功 + checkpoint 精确推进")
    void s3_failureKeepsPelThenRecoveryRedispatches() throws Exception {
        C6cRedisEvent payload = new C6cRedisEvent("s3-value");
        projection.failRemaining.put(payload.getId(), new AtomicInteger(1));
        eventBus.publish(new C6cRedisEventData("env-s3-" + payload.getId(), payload, Instant.now()))
                .join();
        String recordId = lastRecordId();

        // 首投失败：invoker 事务回滚 → 读模型无行、checkpoint 不推进到失败记录、消息留 PEL
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10))
                .pollInterval(java.time.Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(projection.attempts(payload.getId()))
                        .as("首投应到达投影并抛错").isEqualTo(1));
        assertThat(readRepo.findById(payload.getId()))
                .as("失败事务回滚：读模型零脏写").isEmpty();
        String positionDuringFailure = checkpointPosition("redis:" + mainStreamKey());
        assertThat(comparableRecordId(positionDuringFailure))
                .as("失败期间 checkpoint 不得推进到失败记录")
                .isLessThan(comparableRecordId(recordId));
        assertThat(pendingCount()).as("失败消息保留 PEL").isEqualTo(1);

        // 恢复：min-idle(200ms) 过后 runOnce XCLAIM 重投 → 成功 ACK
        Thread.sleep(300);
        recoveryScheduler.runOnce();

        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10))
                .pollInterval(java.time.Duration.ofMillis(200))
                .untilAsserted(() -> {
                    assertThat(projection.attempts(payload.getId()))
                            .as("recovery 重投到达投影").isEqualTo(2);
                    assertThat(readRepo.findById(payload.getId()))
                            .as("恢复后读模型落行").isPresent();
                    assertThat(checkpointPosition("redis:" + mainStreamKey()))
                            .as("checkpoint 精确 = 该消息 RecordId").isEqualTo(recordId);
                    assertThat(pendingCount()).as("重投成功后 ACK，PEL 清空").isZero();
                });
    }

    // ---------- S4 / S5 ----------

    @Test
    @Order(4)
    @DisplayName("S4：停-投-续——重启 lastConsumed 续传，波①不重投影，checkpoint=停机期 RecordId")
    void s4_stopPublishResume() throws Exception {
        String s4StreamKey;
        S4ResumeEvent wave1 = new S4ResumeEvent();
        String recordId1;

        try (org.springframework.context.ConfigurableApplicationContext ctx1 = startS4App()) {
            s4StreamKey = ctx1.getBean(RedisStreamProperties.class).buildStreamKey(S4_TOPIC);
            S4ResumeProjection projection1 = ctx1.getBean(S4ResumeProjection.class);
            ctx1.getBean(IntegrationEventBus.class)
                    .publish(new S4ResumeEventData("env-s4-w1-" + wave1.getId(), wave1)).join();

            String finalKey = s4StreamKey;
            org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10))
                    .pollInterval(java.time.Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        assertThat(projection1.count(wave1.getId())).as("波① 投影一次").isEqualTo(1);
                        assertThat(checkpointPosition(ctx1, "S4ResumeProjection", "redis:" + finalKey))
                                .isNotNull();
                    });
            recordId1 = checkpointPosition(ctx1, "S4ResumeProjection", "redis:" + s4StreamKey);
        }
        // ctx1 关闭：消费者停

        // 停机窗口：直连生产 RedisStreamService（独立 Lettuce 工厂，不取 ctx bean）写 backlog
        S4ResumeEvent downtime = new S4ResumeEvent();
        String recordId2;
        var standaloneFactory = new org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory(
                new org.springframework.data.redis.connection.RedisStandaloneConfiguration(
                        REDIS.getHost(), REDIS.getMappedPort(RedisContainerFixture.REDIS_PORT)));
        standaloneFactory.afterPropertiesSet();
        try {
            StringRedisTemplate standalone = new StringRedisTemplate();
            standalone.setConnectionFactory(standaloneFactory);
            standalone.setDefaultSerializer(new org.springframework.data.redis.serializer.StringRedisSerializer());
            standalone.afterPropertiesSet();
            String json = new com.orion.eventbus.redis.codec.GsonEventJsonCodec()
                    .encode(new S4ResumeEventData("env-s4-dt-" + downtime.getId(), downtime));
            recordId2 = new com.orion.eventbus.redis.RedisStreamService(standalone)
                    .sendMessage(s4StreamKey, json).getValue();
        } finally {
            standaloneFactory.destroy();
        }

        // 续：ctx2 从消费组位点续传
        try (org.springframework.context.ConfigurableApplicationContext ctx2 = startS4App()) {
            S4ResumeProjection projection2 = ctx2.getBean(S4ResumeProjection.class);
            String finalKey = s4StreamKey;
            org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10))
                    .pollInterval(java.time.Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        assertThat(projection2.count(downtime.getId()))
                                .as("停机期 backlog 续传投影一次").isEqualTo(1);
                        assertThat(projection2.count(wave1.getId()))
                                .as("波① 不重投影（位点续传 + received_event 双保险）").isZero();
                        assertThat(checkpointPosition(ctx2, "S4ResumeProjection", "redis:" + finalKey))
                                .as("checkpoint = 停机期 RecordId").isEqualTo(recordId2);
                        var pending = ctx2.getBean(StringRedisTemplate.class).opsForStream()
                                .pending(finalKey, "consumer:group:" + S4_GROUP);
                        assertThat(pending == null ? -1 : pending.getTotalPendingMessages())
                                .as("S4 消费组 PEL 清空").isZero();
                    });
        }
        assertThat(comparableRecordId(recordId2))
                .as("停机期 RecordId 晚于波①").isGreaterThan(comparableRecordId(recordId1));
    }

    @Test
    @Order(5)
    @DisplayName("S5：DLQ 边界——超 max-delivery-count 转 DLQ，投影不再触发、checkpoint 不推进")
    void s5_dlqBoundary() throws Exception {
        C6cRedisEvent payload = new C6cRedisEvent("s5-value");
        projection.failRemaining.put(payload.getId(), new AtomicInteger(Integer.MAX_VALUE));
        eventBus.publish(new C6cRedisEventData("env-s5-" + payload.getId(), payload, Instant.now()))
                .join();
        String recordId = lastRecordId();
        String dlqKey = mainStreamKey() + ".dlq";

        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10))
                .pollInterval(java.time.Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(projection.attempts(payload.getId()))
                        .as("首投到达").isGreaterThanOrEqualTo(1));

        // 反复 runOnce 直至 deliveryCount 达阈值转 DLQ（max-delivery-count=3）
        Long dlqSize = 0L;
        for (int i = 0; i < 6 && (dlqSize == null || dlqSize == 0); i++) {
            Thread.sleep(300);
            recoveryScheduler.runOnce();
            dlqSize = redisTemplate.opsForStream().size(dlqKey);
        }

        assertThat(dlqSize).as("超限消息转 DLQ").isEqualTo(1L);
        assertThat(pendingCount()).as("原 stream PEL 已转移并 ACK").isZero();
        assertThat(projection.attempts(payload.getId()))
                .as("投递次数封顶于 max-delivery-count").isEqualTo(3);
        assertThat(readRepo.findById(payload.getId()))
                .as("始终失败：读模型零脏写").isEmpty();
        assertThat(comparableRecordId(checkpointPosition("redis:" + mainStreamKey())))
                .as("checkpoint 不推进到 DLQ 消息").isLessThan(comparableRecordId(recordId));
        projection.failRemaining.remove(payload.getId());
    }

    // ---------- S4 专用 App 与 fixtures ----------

    private static org.springframework.context.ConfigurableApplicationContext startS4App() {
        // 命令行参数优先于 classpath 上 example-bootstrap application.yaml（C6b startResumeApp 同款）
        String[] args = {
                "--spring.datasource.url=" + MYSQL.getJdbcUrl(),
                "--spring.datasource.username=" + MYSQL.getUsername(),
                "--spring.datasource.password=" + MYSQL.getPassword(),
                "--spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
                "--spring.jpa.hibernate.ddl-auto=update",
                "--spring.jpa.show-sql=false",
                "--spring.main.web-application-type=none",
                "--spring.sql.init.mode=never",
                "--spring.data.redis.host=" + REDIS.getHost(),
                "--spring.data.redis.port=" + REDIS.getMappedPort(RedisContainerFixture.REDIS_PORT),
                "--orion.redis.stream.consumer-group=" + S4_GROUP,
                "--orion.redis.stream.recovery.min-idle-time-ms=200",
                "--orion.redis.stream.recovery.scan-interval-ms=300000",
                "--orion.event.consumer-id=" + S4_GROUP,
                "--orion.outbox.enabled=false",
                "--orion.projection.enabled=true",
                "--orion.jpa.domain-repository=com.orion.it.cqrs.fidelity.redis.__no_domain_resume__",
                // 禁止 AutoConfigurationPackages 扫到本 IT 的 @QueryHandler（需 JPA repo，S4 app 未启用）
                "--orion.handler.scan-packages=com.orion.it.cqrs.fidelity.redis.__no_handlers_resume__",
                "--spring.autoconfigure.exclude="
                        + "org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration,"
                        + "org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration,"
                        + "org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration,"
                        + "com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig,"
                        + "com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig,"
                        + "com.orion.eventbus.kafka.config.KafkaTopicAdminAutoConfig,"
                        + "com.orion.outbox.jpa.config.OutboxJpaAutoConfig,"
                        + "org.redisson.spring.starter.RedissonAutoConfigurationV2"
        };
        return new org.springframework.boot.builder.SpringApplicationBuilder(S4ResumeApp.class).run(args);
    }

    static String checkpointPosition(org.springframework.context.ApplicationContext appCtx,
                                     String projectionName, String shard) {
        TransactionTemplate localTx = appCtx.getBean(TransactionTemplate.class);
        return localTx.execute(status -> appCtx.getBean(EntityManager.class).createQuery(
                        "SELECT e.lastProcessedPosition FROM ProjectionCheckpointEntity e "
                                + "WHERE e.projectionName = :n AND e.shard = :s", String.class)
                .setParameter("n", projectionName)
                .setParameter("s", shard)
                .getResultStream().findFirst().orElse(null));
    }

    @Subscribe(S4_TOPIC)
    public static class S4ResumeEvent extends IntegrationEvent {
        public S4ResumeEvent() {
            super();
        }
    }

    public static class S4ResumeEventData implements IntegrationEventData<S4ResumeEvent> {
        private final String eventId;
        private final S4ResumeEvent payload;

        public S4ResumeEventData(String eventId, S4ResumeEvent payload) {
            this.eventId = eventId;
            this.payload = payload;
        }

        @Override public String getEventId() { return eventId; }
        @Override public S4ResumeEvent getPayload() { return payload; }
        @Override public Instant getTimestamp() { return Instant.now(); }
        @Override public String getTopic() { return S4_TOPIC; }
        @Override public Class<S4ResumeEvent> getType() { return S4ResumeEvent.class; }
    }

    /** S4 in-memory 计数投影（checkpoint 走生产 store，读模型语义 S1 已证，不重复）。 */
    public static class S4ResumeProjection implements Projection<S4ResumeEvent> {
        private final ConcurrentHashMap<String, AtomicInteger> counts = new ConcurrentHashMap<>();

        @Override
        public void on(S4ResumeEvent event) {
            counts.computeIfAbsent(event.getId(), k -> new AtomicInteger()).incrementAndGet();
        }

        @Override
        public String projectionName() {
            return "S4ResumeProjection";
        }

        int count(String payloadId) {
            AtomicInteger n = counts.get(payloadId);
            return n == null ? 0 : n.get();
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class S4ResumeApp {

        @Bean
        @Primary
        IntegrationEventTopicProvider topicProvider() {
            return () -> Set.of(S4_TOPIC);
        }

        @Bean
        @Primary
        IntegrationEventTypeResolver typeResolver() {
            return topic -> S4_TOPIC.equals(topic) ? S4ResumeEvent.class : null;
        }

        @Bean
        S4ResumeProjection s4ResumeProjection() {
            return new S4ResumeProjection();
        }

        @Bean
        OutboxEventRepository outboxEventRepository() {
            return mock(OutboxEventRepository.class);
        }

        @Bean
        OutboxEventFactory outboxEventFactory() {
            return mock(OutboxEventFactory.class);
        }

        @Bean
        OutboxEventService outboxEventService() {
            return mock(OutboxEventService.class);
        }

        @Bean
        WorkerIdGenerator workerIdGenerator() {
            return mock(WorkerIdGenerator.class);
        }

        @Bean
        com.orion.event.bus.EventBus eventBus() {
            return mock(com.orion.event.bus.EventBus.class);
        }
    }

    // ---------- 断言辅助 ----------

    String lastRecordId() {
        var records = redisTemplate.opsForStream()
                .range(mainStreamKey(), org.springframework.data.domain.Range.unbounded());
        assertThat(records).as("stream 应已有记录").isNotEmpty();
        return records.get(records.size() - 1).getId().getValue();
    }

    long pendingCount() {
        var summary = redisTemplate.opsForStream()
                .pending(mainStreamKey(), streamProperties.getFullConsumerGroup());
        return summary == null ? -1 : summary.getTotalPendingMessages();
    }

    /** RecordId "<ms>-<seq>" → 可比较 long 对（ms*1e6+seq，测试断言用）。 */
    static long comparableRecordId(String recordId) {
        String[] parts = recordId.split("-");
        return Long.parseLong(parts[0]) * 1_000_000L + Long.parseLong(parts[1]);
    }

    String mainStreamKey() {
        return streamProperties.buildStreamKey(MAIN_TOPIC);
    }

    String checkpointPosition(String shard) {
        return tx.execute(status -> entityManager.createQuery(
                        "SELECT e.lastProcessedPosition FROM ProjectionCheckpointEntity e "
                                + "WHERE e.projectionName = :n AND e.shard = :s", String.class)
                .setParameter("n", projection.projectionName())
                .setParameter("s", shard)
                .getResultStream().findFirst().orElse(null));
    }

    // ---------- fixtures ----------

    @Subscribe(MAIN_TOPIC)
    public static class C6cRedisEvent extends IntegrationEvent {
        private final String val;

        public C6cRedisEvent(String val) {
            super();
            this.val = val;
        }

        public String getVal() {
            return val;
        }
    }

    public static class C6cRedisEventData implements IntegrationEventData<C6cRedisEvent> {
        private final String eventId;
        private final C6cRedisEvent payload;
        private final Instant timestamp;

        public C6cRedisEventData(String eventId, C6cRedisEvent payload, Instant timestamp) {
            this.eventId = eventId;
            this.payload = payload;
            this.timestamp = timestamp;
        }

        @Override public String getEventId() { return eventId; }
        @Override public C6cRedisEvent getPayload() { return payload; }
        @Override public Instant getTimestamp() { return timestamp; }
        @Override public String getTopic() { return MAIN_TOPIC; }
        @Override public Class<C6cRedisEvent> getType() { return C6cRedisEvent.class; }
    }

    @Entity
    @Table(name = "c6c_redis_read_row")
    public static class C6cRedisReadRow {
        @Id
        private String eventId;
        private String val;

        protected C6cRedisReadRow() {
        }

        C6cRedisReadRow(String eventId, String val) {
            this.eventId = eventId;
            this.val = val;
        }

        public String getEventId() { return eventId; }
        public String getVal() { return val; }
    }

    interface C6cRedisReadRepository extends JpaRepository<C6cRedisReadRow, String> {
    }

    /** JPA 读模型投影：on() 在生产 invoker 事务内执行（同库三写同事务，C3a 契约）。 */
    public static class C6cRedisProjection implements Projection<C6cRedisEvent> {
        final ConcurrentHashMap<String, AtomicInteger> attempts = new ConcurrentHashMap<>();
        final ConcurrentHashMap<String, AtomicInteger> failRemaining = new ConcurrentHashMap<>();
        private final C6cRedisReadRepository repo;

        C6cRedisProjection(C6cRedisReadRepository repo) {
            this.repo = repo;
        }

        @Override
        public void on(C6cRedisEvent event) {
            attempts.computeIfAbsent(event.getId(), k -> new AtomicInteger()).incrementAndGet();
            AtomicInteger remaining = failRemaining.get(event.getId());
            if (remaining != null && remaining.getAndDecrement() > 0) {
                throw new IllegalStateException("test-induced projection failure for " + event.getId());
            }
            repo.save(new C6cRedisReadRow(event.getId(), event.getVal()));
        }

        @Override
        public String projectionName() {
            return "C6cRedisProjection";
        }

        int attempts(String payloadId) {
            AtomicInteger n = attempts.get(payloadId);
            return n == null ? 0 : n.get();
        }
    }

    record C6cRedisRowQuery(String eventId) implements Query<Optional<String>> {
    }

    @QueryHandler
    public static class C6cRedisRowQueryHandler implements RequestHandler<C6cRedisRowQuery, Optional<String>> {
        private final C6cRedisReadRepository repo;

        C6cRedisRowQueryHandler(C6cRedisReadRepository repo) {
            this.repo = repo;
        }

        @Override
        public Optional<String> exec(C6cRedisRowQuery request) {
            return repo.findById(request.eventId()).map(C6cRedisReadRow::getVal);
        }
    }

    // ---------- TestApp ----------

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            WebMvcAutoConfiguration.class,
            MongoAutoConfiguration.class,
            MongoDataAutoConfiguration.class,
            OrionEventBusKafkaAutoConfig.class,
            KafkaConsumerAutoConfig.class,
            KafkaTopicAdminAutoConfig.class,
            OutboxJpaAutoConfig.class,
            RedissonAutoConfigurationV2.class
    })
    // 仅扫本 IT 实体/仓储；生产 com.orion.jpa.* / projection.jpa 由 AutoConfig 负责（C6b 同款）
    @EntityScan(basePackages = "com.orion.it.cqrs.fidelity.redis")
    @EnableJpaRepositories(basePackages = "com.orion.it.cqrs.fidelity.redis", considerNestedRepositories = true)
    static class TestApp {

        @Bean
        @Primary
        IntegrationEventTopicProvider topicProvider() {
            return () -> Set.of(MAIN_TOPIC);
        }

        @Bean
        @Primary
        IntegrationEventTypeResolver typeResolver() {
            return topic -> MAIN_TOPIC.equals(topic) ? C6cRedisEvent.class : null;
        }

        @Bean
        C6cRedisProjection c6cRedisProjection(C6cRedisReadRepository repo) {
            return new C6cRedisProjection(repo);
        }

        @Bean
        C6cRedisRowQueryHandler c6cRedisRowQueryHandler(C6cRedisReadRepository repo) {
            return new C6cRedisRowQueryHandler(repo);
        }

        // Outbox 旁路（enabled=false 时 starter-jpa 仍求值参数；镜像 C6b ResumeTestApp）
        @Bean
        OutboxEventRepository outboxEventRepository() {
            return mock(OutboxEventRepository.class);
        }

        @Bean
        OutboxEventFactory outboxEventFactory() {
            return mock(OutboxEventFactory.class);
        }

        @Bean
        OutboxEventService outboxEventService() {
            return mock(OutboxEventService.class);
        }

        @Bean
        WorkerIdGenerator workerIdGenerator() {
            return mock(WorkerIdGenerator.class);
        }

        @Bean
        com.orion.event.bus.EventBus eventBus() {
            return mock(com.orion.event.bus.EventBus.class);
        }
    }
}
