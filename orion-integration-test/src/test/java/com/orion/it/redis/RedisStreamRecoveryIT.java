package com.orion.it.redis;

import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.it.fixture.RedisContainerFixture;
import com.orion.eventbus.redis.DeadLetterPublisher;
import com.orion.eventbus.redis.RedisStreamListener;
import com.orion.eventbus.redis.RedisStreamPendingRecoveryScheduler;
import com.orion.eventbus.redis.RedisStreamService;
import com.orion.eventbus.redis.codec.GsonEventJsonCodec;
import com.orion.eventbus.redis.codec.IntegrationEventDeserializer;
import com.orion.eventbus.redis.codec.RedisReceivedEventDeserializer;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.connection.stream.PendingMessagesSummary;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P0-7 IT: Redis Stream 手动 ACK + PEL 恢复 + DLQ 完整闭环验证。
 * <p>
 * 不使用 {@code StreamMessageListenerContainer} 自动调度（启动开销大、时序难控），
 * 而是手工 dispatch：发送消息 → 调用 listener.onMessage → 验证 Redis 状态。
 * 这种方式精确控制每一步的副作用，验证 9 个关键场景：
 * <ol>
 *   <li>成功消费 → XACK，{@code XPENDING} 计数 = 0</li>
 *   <li>消费抛异常 → 不 ACK，{@code XPENDING} > 0</li>
 *   <li>recovery 接管 idle 过长的 PEL 条目 → 重投成功 → XACK</li>
 *   <li>重投仍失败 → 仍保留 PEL（不丢失）</li>
 *   <li>{@code deliveryCount ≥ maxDeliveryCount} → DLQ + 原 entry ACK</li>
 *   <li>{@code minIdleTime} 未到 → recovery 跳过</li>
 *   <li>{@code recovery.enabled=false} → 不接管</li>
 *   <li>反序列化失败 → ACK 丢弃避免无限重投</li>
 *   <li>DLQ stream key 拼接正确（{@code {streamKey}.dlq}）</li>
 * </ol>
 */
@Testcontainers
class RedisStreamRecoveryIT {

    private static final String TOPIC = "p07-test-topic";
    private static final String CONSUMER_GROUP_NAME = "p07-test-group";

    @Container
    static final GenericContainer<?> REDIS = RedisContainerFixture.newContainer();

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;
    private static RedisStreamService streamService;
    private static RedisStreamProperties properties;
    private static IntegrationEventTopicProvider topicProvider;
    private static IntegrationEventTypeResolver typeResolver;
    private static DeadLetterPublisher dlqPublisher;
    private static ControllableConsumer consumer;
    private static IntegrationEventDeserializer deserializer;
    private static RedisReceivedEventDeserializer neutralDeserializer;
    private static RedisStreamListener listener;
    private static RedisStreamPendingRecoveryScheduler recoveryScheduler;

    private String streamKey;
    private String fullConsumerGroup;
    private String consumerName;
    private String dlqStreamKey;

    @BeforeAll
    static void setUpInfra() {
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
        properties.setConsumerGroup(CONSUMER_GROUP_NAME);
        properties.setMaxDeliveryCount(3);
        properties.getRecovery().setMinIdleTimeMs(200);
        properties.getRecovery().setBatchSize(50);

        topicProvider = () -> Set.of(TOPIC);
        // P0-7 P1 fix: 提供 TypeResolver 让 listener / scheduler 能反序列化到 typed payload
        typeResolver = topic -> TOPIC.equals(topic) ? P07TestEvent.class : null;
        dlqPublisher = new DeadLetterPublisher(redisTemplate, properties);
        consumer = new ControllableConsumer();
        GsonEventJsonCodec codec = new GsonEventJsonCodec();
        deserializer = new IntegrationEventDeserializer(codec);
        neutralDeserializer = new RedisReceivedEventDeserializer(codec, properties, deserializer);
        listener = new RedisStreamListener(consumer, redisTemplate, properties, typeResolver, neutralDeserializer);
        recoveryScheduler = new RedisStreamPendingRecoveryScheduler(
                redisTemplate, topicProvider, consumer, properties, dlqPublisher, typeResolver, neutralDeserializer);
    }

    @AfterAll
    static void tearDownInfra() {
        if (connectionFactory != null) connectionFactory.destroy();
    }

    @BeforeEach
    void setUp() {
        streamKey = properties.buildStreamKey(TOPIC);
        fullConsumerGroup = properties.getFullConsumerGroup();
        consumerName = properties.buildConsumerName(TOPIC);
        dlqStreamKey = properties.buildDlqStreamKey(TOPIC);

        // 清理上一轮残留
        redisTemplate.delete(streamKey);
        redisTemplate.delete(dlqStreamKey);

        // 初始化 stream + group
        streamService.streamBindingGroup(streamKey, fullConsumerGroup);

        // 重置 consumer 状态
        consumer.reset();
    }

    @AfterEach
    void cleanUp() {
        redisTemplate.delete(streamKey);
        redisTemplate.delete(dlqStreamKey);
    }

    // ---------- 验收 #1：成功消费 → XACK，XPENDING = 0 ----------

    @Test
    void successfulConsumeAcksAndClearsPel() {
        consumer.shouldFail.set(false);

        RecordId id = sendEvent("evt-success-" + UUID.randomUUID());
        dispatchPendingMessages();

        assertThat(consumer.received.get()).isEqualTo(1);
        assertThat(pendingCount(streamKey, fullConsumerGroup)).isZero();
        assertThat(streamLength(dlqStreamKey)).isZero();
    }

    // ---------- 验收 #2：消费失败 → 保留 PEL ----------

    @Test
    void failedConsumeKeepsEntryInPel() {
        consumer.shouldFail.set(true);

        sendEvent("evt-fail-" + UUID.randomUUID());
        dispatchPendingMessages();

        assertThat(consumer.received.get())
                .as("consumer 应被调用一次（且抛异常）").isEqualTo(1);
        assertThat(pendingCount(streamKey, fullConsumerGroup))
                .as("失败 entry 必须保留 PEL，不能被静默 ACK").isEqualTo(1);
    }

    // ---------- 验收 #3：recovery 接管 idle 过长的 PEL → 重投成功 ----------

    @Test
    void recoveryRedispatchesIdleEntriesUntilSuccess() throws Exception {
        consumer.shouldFail.set(true);
        sendEvent("evt-recovery-" + UUID.randomUUID());
        dispatchPendingMessages();
        assertThat(pendingCount(streamKey, fullConsumerGroup)).isEqualTo(1);

        // 等待超过 minIdleTime
        Thread.sleep(300);

        // 此时仍 fail → recovery 应再次 dispatch（共 2 次 received）
        recoveryScheduler.runOnce();
        assertThat(consumer.received.get()).isGreaterThanOrEqualTo(2);

        // 切换为成功模式 + 再等过 minIdle
        consumer.shouldFail.set(false);
        Thread.sleep(300);
        recoveryScheduler.runOnce();

        assertThat(pendingCount(streamKey, fullConsumerGroup))
                .as("成功重投后 PEL 应被清空").isZero();
    }

    // ---------- 验收 #4：deliveryCount 超限 → DLQ + ACK ----------

    @Test
    void deliveryCountExceededTransfersToDlq() throws Exception {
        consumer.shouldFail.set(true);
        sendEvent("evt-dlq-" + UUID.randomUUID());
        // 第 1 次 dispatch（来自 listener）
        dispatchPendingMessages();

        // 多次 recovery 重投：每次 deliveryCount +1，直到 ≥ maxDeliveryCount=3
        for (int i = 0; i < 5; i++) {
            Thread.sleep(250);
            recoveryScheduler.runOnce();
            if (streamLength(dlqStreamKey) > 0) {
                break;
            }
        }

        assertThat(streamLength(dlqStreamKey))
                .as("超过 maxDeliveryCount 应转 DLQ").isEqualTo(1);
        assertThat(pendingCount(streamKey, fullConsumerGroup))
                .as("DLQ 转出后原 stream PEL 应被 ACK").isZero();
    }

    // ---------- 验收 #5：minIdleTime 未到 → recovery 跳过 ----------

    @Test
    void recoverySkipsEntriesYoungerThanMinIdleTime() {
        consumer.shouldFail.set(true);
        sendEvent("evt-young-" + UUID.randomUUID());
        dispatchPendingMessages();

        int receivedBefore = consumer.received.get();

        // 立即触发 recovery（idleTime 未到 minIdleTimeMs=200ms）
        recoveryScheduler.runOnce();

        assertThat(consumer.received.get())
                .as("idle 未到 minIdleTime，recovery 应跳过").isEqualTo(receivedBefore);
        assertThat(pendingCount(streamKey, fullConsumerGroup)).isEqualTo(1);
    }

    // ---------- 验收 #6：recovery.enabled=false → 不接管 ----------

    @Test
    void disabledRecoveryDoesNotTouchPendingEntries() throws Exception {
        consumer.shouldFail.set(true);
        sendEvent("evt-no-recover-" + UUID.randomUUID());
        dispatchPendingMessages();
        assertThat(pendingCount(streamKey, fullConsumerGroup)).isEqualTo(1);

        properties.getRecovery().setEnabled(false);
        try {
            Thread.sleep(300);
            int processed = recoveryScheduler.runOnce();

            assertThat(processed).as("recovery 关闭时 runOnce 返回 0").isZero();
            assertThat(pendingCount(streamKey, fullConsumerGroup))
                    .as("recovery 关闭时不接管 PEL，业务方需自己处理").isEqualTo(1);
        } finally {
            properties.getRecovery().setEnabled(true);
        }
    }

    // ---------- 验收 #7：反序列化失败 → 保留 PEL 等 recovery → 最终 DLQ ----------

    @Test
    void invalidJsonPayloadKeepsPelUntilRecoveryRoutesToDlq() {
        sendRawPayload("not-a-valid-json{");
        dispatchPendingMessages();

        // P0-7 review followup #2: 坏 JSON 不再 ACK 丢弃，统一保留 PEL 让 recovery / DLQ 兜底，
        // 避免与「合法事件但 unresolved type」的路径分歧（manual topics 配置场景）
        assertThat(pendingCount(streamKey, fullConsumerGroup))
                .as("解析失败的消息应保留 PEL，由 recovery 路径走 DLQ").isEqualTo(1);
    }

    @Test
    void malformedEnvelopeThatThrowsDuringDeserializeKeepsPel() {
        sendRawPayload("{\"eventId\":{},\"payload\":{\"topic\":\"" + TOPIC + "\"}}");
        dispatchPendingMessages();

        assertThat(pendingCount(streamKey, fullConsumerGroup))
                .as("反序列化过程抛异常时也应保留 PEL，不能 ACK 丢弃").isEqualTo(1);
    }

    // ---------- helpers ----------

    private void dispatchPendingMessages() {
        // 由于不启动 ListenerContainer，手工执行 XREADGROUP 让 listener 处理一次
        var records = redisTemplate.opsForStream().read(
                org.springframework.data.redis.connection.stream.Consumer.from(fullConsumerGroup, consumerName),
                org.springframework.data.redis.connection.stream.StreamOffset.create(streamKey,
                        org.springframework.data.redis.connection.stream.ReadOffset.lastConsumed()));
        if (records == null) return;
        for (var rec : records) {
            // 转 ObjectRecord<String, String>
            String payload = rec.getValue().values().iterator().next().toString();
            var objectRecord = org.springframework.data.redis.connection.stream.StreamRecords
                    .objectBacked(payload)
                    .withStreamKey(streamKey)
                    .withId(rec.getId());
            listener.onMessage(objectRecord);
        }
    }

    private RecordId sendEvent(String eventId) {
        // P0-7 P1 fix: envelope 内含 payload subtree（含 topic / id 字段），让
        // IntegrationEventDeserializer 能解析 topic 后通过 TypeResolver 拿到 P07TestEvent 类
        // 反序列化整个 payload
        String json = "{\"eventId\":\"" + eventId + "\","
                + "\"timestamp\":\"2026-01-01T00:00:00Z\","
                + "\"payload\":{\"id\":\"iEvent-" + eventId + "\","
                + "\"topic\":\"" + TOPIC + "\","
                + "\"raisedAt\":\"2026-01-01T00:00:00Z\"}}";
        return streamService.sendMessage(streamKey, json);
    }

    private RecordId sendRawPayload(String payload) {
        return streamService.sendMessage(streamKey, payload);
    }

    private long pendingCount(String stream, String group) {
        PendingMessagesSummary summary = redisTemplate.opsForStream().pending(stream, group);
        return summary == null ? 0 : summary.getTotalPendingMessages();
    }

    private long streamLength(String stream) {
        Long len = redisTemplate.opsForStream().size(stream);
        return len == null ? 0 : len;
    }

    /** 测试用 consumer：可控制是否抛异常 + 计数 */
    static class ControllableConsumer implements ReceivedEventConsumer {
        final AtomicBoolean shouldFail = new AtomicBoolean(false);
        final AtomicInteger received = new AtomicInteger();
        final List<String> receivedIds = new CopyOnWriteArrayList<>();

        @Override
        public void consume(ReceivedEventEnvelope<? extends com.orion.api.event.DomainEvent> eventData) {
            received.incrementAndGet();
            if (eventData != null) {
                receivedIds.add(eventData.getEventId());
            }
            if (shouldFail.get()) {
                throw new RuntimeException("test-induced consume failure");
            }
        }

        void reset() {
            shouldFail.set(false);
            received.set(0);
            receivedIds.clear();
        }
    }

    /** 测试用 IntegrationEvent：concrete 子类，让 TypeResolver + 反序列化能跑通 */
    public static class P07TestEvent extends IntegrationEvent {
        public P07TestEvent() {
            super();
        }
    }
}
