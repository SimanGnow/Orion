package com.orion.it.event;

import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.eventbus.redis.DeadLetterPublisher;
import com.orion.eventbus.redis.RedisStreamListener;
import com.orion.eventbus.redis.RedisStreamPendingRecoveryScheduler;
import com.orion.eventbus.redis.RedisStreamService;
import com.orion.eventbus.redis.codec.GsonEventJsonCodec;
import com.orion.eventbus.redis.codec.IntegrationEventDeserializer;
import com.orion.eventbus.redis.codec.RedisReceivedEventDeserializer;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.it.fixture.RedisContainerFixture;
import com.orion.jpa.repository.JpaReceivedEventRepository;
import com.orion.jpa.repository.ReceivedEventJpaRepository;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.PendingMessagesSummary;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P2-9 ②：received_event 消费幂等在 <b>Redis 重投</b> 下的端到端协同（收口 P2-7 验收 ④）。
 *
 * <p>真实 {@link RedisStreamListener} + {@link RedisStreamPendingRecoveryScheduler}（真 Redis 容器）+
 * 真实 {@link IntegrationEventHandlerInvoker} 作为 {@code IntegrationEventConsumer}（写真 MySQL 的
 * {@code received_event} + 按 {@code payload.getClass()} 派发 handler）。验证「同一 event_id 经 Redis 重投
 * 不会重复处理」——P2-7 已交付每 consumer 一次机制（①②③ 单机），本 IT 补 P0-7 Redis 手动 ACK / PEL 重投协同。</p>
 *
 * <ul>
 *   <li>{@link #duplicateDeliveryViaListenerProcessedOnce} —— at-least-once：同一 event_id 两条 stream entry
 *       经 listener 投递，handler 仅跑一次（第二次复合唯一冲突幂等跳过），两条都 XACK。</li>
 *   <li>{@link #recoveryRedeliveryProcessedOnce} —— PEL 重投：首投处理完成但 ACK 前"崩溃"（entry 留 PEL），
 *       recovery {@code XCLAIM} 重投同一 entry → invoker 幂等跳过 → handler 不再执行 → 重投后 PEL 清空。</li>
 * </ul>
 */
@SpringBootTest(classes = RedisReplayIdempotencyIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class RedisReplayIdempotencyIT {

    private static final String TOPIC = "p2-9-replay-topic";
    private static final String CONSUMER_GROUP = "p2-9-replay-group";
    private static final String CONSUMER_ID = "consumer-A";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Container
    static final GenericContainer<?> REDIS = RedisContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackages = "com.orion.jpa.entity")
    @EnableJpaRepositories(basePackages = "com.orion.jpa.repository")
    static class TestApplication {
        @Bean
        JpaReceivedEventRepository jpaReceivedEventRepository(ReceivedEventJpaRepository jpaRepository) {
            return new JpaReceivedEventRepository(jpaRepository);
        }
    }

    @Autowired
    private JpaReceivedEventRepository receivedEventRepository;
    @Autowired
    private ReceivedEventJpaRepository jpaRepository;

    // Redis 侧基础设施（容器静态，连接静态；listener/recovery 绑定 invoker 在 @BeforeEach 重建）
    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;
    private static RedisStreamService streamService;
    private static RedisStreamProperties properties;
    private static IntegrationEventTypeResolver typeResolver;
    private static DeadLetterPublisher dlqPublisher;

    private String streamKey;
    private String fullConsumerGroup;
    private String consumerName;
    private CountingHandler handler;
    private ReceivedEventHandlerInvoker invoker;
    private RedisStreamListener listener;
    private RedisStreamPendingRecoveryScheduler recoveryScheduler;
    private IntegrationEventDeserializer deserializer;
    private RedisReceivedEventDeserializer neutralDeserializer;
    private PureDomainCountingHandler pureDomainHandler;

    @BeforeAll
    static void setUpRedisInfra() {
        RedisStandaloneConfiguration cfg = new RedisStandaloneConfiguration(
                REDIS.getHost(), REDIS.getMappedPort(RedisContainerFixture.REDIS_PORT));
        connectionFactory = new LettuceConnectionFactory(cfg);
        connectionFactory.afterPropertiesSet();

        redisTemplate = new StringRedisTemplate();
        redisTemplate.setDefaultSerializer(new StringRedisSerializer());
        redisTemplate.setConnectionFactory(connectionFactory);
        redisTemplate.afterPropertiesSet();

        streamService = new RedisStreamService(redisTemplate);

        properties = new RedisStreamProperties();
        properties.setConsumerGroup(CONSUMER_GROUP);
        properties.setMaxDeliveryCount(99);                  // 不触发 DLQ，专注幂等
        properties.getRecovery().setMinIdleTimeMs(200);
        properties.getRecovery().setBatchSize(50);

        typeResolver = topic -> TOPIC.equals(topic) ? ReplayTestEvent.class : null;
        dlqPublisher = new DeadLetterPublisher(redisTemplate, properties);
    }

    @AfterAll
    static void tearDownRedisInfra() {
        if (connectionFactory != null) connectionFactory.destroy();
    }

    @BeforeEach
    void setUp() {
        streamKey = properties.buildStreamKey(TOPIC);
        fullConsumerGroup = properties.getFullConsumerGroup();
        consumerName = properties.buildConsumerName(TOPIC);

        redisTemplate.delete(streamKey);
        jpaRepository.deleteAll();

        handler = new CountingHandler();
        pureDomainHandler = new PureDomainCountingHandler();
        EventHandlerRegistry handlerRegistry = new EventHandlerRegistry();
        invoker = new ReceivedEventHandlerInvoker(receivedEventRepository, handlerRegistry, CONSUMER_ID);
        invoker.registerHandler(handler);
        invoker.registerHandler(pureDomainHandler);
        DefaultEventTypeRegistry typeRegistry = new DefaultEventTypeRegistry();
        typeRegistry.register("replay.pure-domain", 1, ReplayPureDomainEvent.class);
        GsonEventJsonCodec codec = new GsonEventJsonCodec(null, typeRegistry);
        deserializer = new IntegrationEventDeserializer(codec);
        neutralDeserializer = new RedisReceivedEventDeserializer(codec, properties, deserializer);
        listener = new RedisStreamListener(invoker, redisTemplate, properties, typeResolver, neutralDeserializer);
        recoveryScheduler = new RedisStreamPendingRecoveryScheduler(
                redisTemplate, () -> Set.of(TOPIC), invoker, properties, dlqPublisher, typeResolver, neutralDeserializer);

        streamService.streamBindingGroup(streamKey, fullConsumerGroup);
    }

    @Test
    void duplicateDeliveryViaListenerProcessedOnce() {
        String eventId = "evt-dup-" + UUID.randomUUID();
        // 同一 event_id 两条 stream entry（at-least-once / 生产者重发）
        streamService.sendMessage(streamKey, envelope(eventId));
        streamService.sendMessage(streamKey, envelope(eventId));

        int dispatched = dispatchPendingMessages();

        assertThat(dispatched).as("两条 duplicate entry 都应被 XREADGROUP 读取并派发").isEqualTo(2);
        assertThat(handler.count.get()).as("同 event_id 重投：handler 仅执行一次").isEqualTo(1);
        assertThat(receivedEventRepository.exists(CONSUMER_ID, eventId)).isTrue();
        assertThat(jpaRepository.count()).as("received_event 单行").isEqualTo(1);
        assertThat(pendingCount()).as("两条 entry 均已 XACK").isZero();
    }

    @Test
    void recoveryRedeliveryProcessedOnce() throws Exception {
        String eventId = "evt-recovery-" + UUID.randomUUID();
        streamService.sendMessage(streamKey, envelope(eventId));

        // 模拟首投处理完成但 ACK 前崩溃：XREADGROUP 让 entry 进 PEL（不 onMessage/ACK）+ 手工 consume 落库
        readIntoPelWithoutAck();
        invoker.consume(neutralDeserializer.deserialize(
                envelope(eventId), streamKey, "manual-0", typeResolver));
        assertThat(handler.count.get()).isEqualTo(1);
        assertThat(pendingCount()).as("ACK 前崩溃：entry 留 PEL").isEqualTo(1);

        // recovery XCLAIM 重投同一 entry → invoker 复合唯一冲突幂等跳过 → handler 不再执行 → XACK
        Thread.sleep(300); // > minIdleTimeMs(200)
        recoveryScheduler.runOnce();

        assertThat(handler.count.get()).as("Redis 重投经 received_event 幂等跳过，handler 不重复执行").isEqualTo(1);
        assertThat(jpaRepository.count()).as("received_event 仍单行").isEqualTo(1);
        assertThat(pendingCount()).as("重投成功后 PEL 清空").isZero();
    }

    @Test
    void duplicateCanonicalPureDomainDeliveryUsesSameReceiptIdentity() {
        String eventId = "evt-pure-" + UUID.randomUUID();
        streamService.sendMessage(streamKey, canonicalEnvelope(eventId));
        streamService.sendMessage(streamKey, canonicalEnvelope(eventId));

        int dispatched = dispatchPendingMessages();

        assertThat(dispatched).isEqualTo(2);
        assertThat(pureDomainHandler.count).hasValue(1);
        assertThat(receivedEventRepository.exists(CONSUMER_ID, eventId)).isTrue();
        assertThat(jpaRepository.count()).isEqualTo(1);
        assertThat(pendingCount()).isZero();
    }

    // ---------- helpers ----------

    /**
     * envelope：{"eventId":..,"timestamp":..,"payload":{"id":..,"topic":TOPIC,"raisedAt":..}}。
     * <p>{@code payload.id == eventId}（与生产发布流一致：envelope eventId 即事件自身 id）——
     * 因 {@code ReceivedEvent} 的幂等键取 {@code payload.getId()}（见 ReceivedEvent#eventId），保持一致便于断言。
     */
    private static String envelope(String eventId) {
        return "{\"eventId\":\"" + eventId + "\","
                + "\"timestamp\":\"2026-01-01T00:00:00Z\","
                + "\"payload\":{\"id\":\"" + eventId + "\","
                + "\"topic\":\"" + TOPIC + "\","
                + "\"raisedAt\":\"2026-01-01T00:00:00Z\"}}";
    }

    private static String canonicalEnvelope(String eventId) {
        return "{\"eventId\":\"" + eventId + "\","
                + "\"timestamp\":\"2026-08-01T01:02:03Z\","
                + "\"eventType\":\"replay.pure-domain\",\"schemaVersion\":1,"
                + "\"topic\":\"" + TOPIC + "\",\"partitionKey\":\"aggregate-1\","
                + "\"originConsumerId\":\"origin-A\","
                + "\"payload\":{\"id\":\"" + eventId + "\","
                + "\"raisedAt\":\"2026-08-01T01:02:03Z\"}}";
    }

    /** 手工 XREADGROUP 让 entry 进 PEL（创建 pending），不调 listener/不 ACK——模拟"已投递但崩溃"。 */
    private void readIntoPelWithoutAck() {
        redisTemplate.opsForStream().read(
                Consumer.from(fullConsumerGroup, consumerName),
                StreamOffset.create(streamKey, ReadOffset.lastConsumed()));
    }

    /** XREADGROUP 后逐条交给真实 listener.onMessage（成功则 XACK）；返回实际读取并派发的条数。 */
    private int dispatchPendingMessages() {
        var records = redisTemplate.opsForStream().read(
                Consumer.from(fullConsumerGroup, consumerName),
                StreamOffset.create(streamKey, ReadOffset.lastConsumed()));
        if (records == null) return 0;
        int dispatched = 0;
        for (var rec : records) {
            String payload = rec.getValue().values().iterator().next().toString();
            var objectRecord = StreamRecords.objectBacked(payload)
                    .withStreamKey(streamKey)
                    .withId(rec.getId());
            listener.onMessage(objectRecord);
            dispatched++;
        }
        return dispatched;
    }

    private long pendingCount() {
        PendingMessagesSummary summary = redisTemplate.opsForStream().pending(streamKey, fullConsumerGroup);
        return summary == null ? 0 : summary.getTotalPendingMessages();
    }

    // ---------- 测试事件 + handler ----------

    /** 测试用 IntegrationEvent：concrete 子类，让 TypeResolver + 反序列化跑通（topic 由 envelope 显式给定）。 */
    public static class ReplayTestEvent extends IntegrationEvent {
        public ReplayTestEvent() {
            super();
        }
    }

    static class CountingHandler implements DomainEventHandler<ReplayTestEvent> {
        final AtomicInteger count = new AtomicInteger();

        @Override
        public void handle(ReplayTestEvent integrationEvent) {
            count.incrementAndGet();
        }
    }

    public static class ReplayPureDomainEvent implements com.orion.api.event.DomainEvent {
        private String id;
        private java.time.Instant raisedAt;

        public ReplayPureDomainEvent() {
        }

        @Override public String getId() { return id; }
        @Override public java.time.Instant getRaisedAt() { return raisedAt; }
    }

    static class PureDomainCountingHandler implements DomainEventHandler<ReplayPureDomainEvent> {
        final AtomicInteger count = new AtomicInteger();

        @Override
        public void handle(ReplayPureDomainEvent event) {
            count.incrementAndGet();
        }
    }
}
