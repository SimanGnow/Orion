package com.orion.eventbus.redis;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.eventbus.redis.codec.GsonEventJsonCodec;
import com.orion.eventbus.redis.codec.IntegrationEventDeserializer;
import com.orion.eventbus.redis.codec.RedisReceivedIntegrationEventData;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.redis.codec.ReceivedIntegrationEventData;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Redis Stream PEL（Pending Entries List）恢复调度器。
 * <p>
 * 对齐 09-execution-plan.md §P0-7 关键设计点：
 * <ul>
 *   <li>Redis Consumer Group 普通 {@code receive} <b>不会</b>自动重投 PEL 中的旧消息，
 *       必须通过 {@code XPENDING + XCLAIM} 显式抢回。</li>
 *   <li>独立 {@code @Scheduled} 任务，周期 {@code orion.redis.stream.recovery.scan-interval-ms}（默认 30s）扫描；</li>
 *   <li>{@code min-idle-time-ms}（默认 60s）：仅恢复 idle 超过该时长的 entry，避免与活跃 consumer 抢消息；</li>
 *   <li>每轮最多接管 {@code batch-size}（默认 100）条；</li>
 *   <li>投递次数 ≥ {@code maxDeliveryCount} 的 entry 转入 DLQ（{@code {streamKey}.dlq}）并 {@code XACK}。</li>
 * </ul>
 */
@Slf4j
@RequiredArgsConstructor
public class RedisStreamPendingRecoveryScheduler {

    private final StringRedisTemplate redisTemplate;
    private final IntegrationEventTopicProvider topicProvider;
    private final IntegrationEventConsumer eventConsumer;
    private final RedisStreamProperties properties;
    private final DeadLetterPublisher deadLetterPublisher;
    /** 可选；缺失时 payload 为 null，重投会被消费方跳过，留 PEL 等下一轮（最终 DLQ） */
    private final IntegrationEventTypeResolver typeResolver;
    /** P2-8 followup [P1]：注入的反序列化器（持装配的 EventJsonCodec），替代原 static 工具内硬编码的 codec。 */
    private final IntegrationEventDeserializer deserializer;

    /**
     * @deprecated 兼容旧 6 参签名；SR-2 退役旧 Redis 聚合壳后，仓内仅剩 RedisStreamRecoveryIT /
     *             RedisReplayIdempotencyIT 两处直接构造调用（SR-3a 删除本构造器时须一并改造）。默认注入无升级链的
     *             {@link GsonEventJsonCodec}。生产装配走全参构造以使用配置的 codec bean。
     */
    @Deprecated
    public RedisStreamPendingRecoveryScheduler(StringRedisTemplate redisTemplate,
                                               IntegrationEventTopicProvider topicProvider,
                                               IntegrationEventConsumer eventConsumer,
                                               RedisStreamProperties properties,
                                               DeadLetterPublisher deadLetterPublisher,
                                               IntegrationEventTypeResolver typeResolver) {
        this(redisTemplate, topicProvider, eventConsumer, properties, deadLetterPublisher, typeResolver,
                new IntegrationEventDeserializer(new GsonEventJsonCodec()));
    }

    /**
     * 周期扫描所有 topic 的 PEL，接管 idle 过长 / 投递超限的 entry。
     */
    @Scheduled(
            fixedDelayString = "${orion.redis.stream.recovery.scan-interval-ms:30000}",
            initialDelayString = "${orion.redis.stream.recovery.scan-interval-ms:30000}"
    )
    public void scanAndRecover() {
        runOnce();
    }

    /**
     * 直接调用入口（绕过 @Scheduled），便于 IT 主动触发验证。
     */
    public int runOnce() {
        if (!properties.getRecovery().isEnabled()) {
            return 0;
        }
        Duration minIdleTime = Duration.ofMillis(properties.getRecovery().getMinIdleTimeMs());
        long batchSize = properties.getRecovery().getBatchSize();
        String consumerGroup = properties.getFullConsumerGroup();

        int recovered = 0;
        for (String topic : topicProvider.getTopics()) {
            String streamKey = properties.buildStreamKey(topic);
            String consumerName = properties.buildConsumerName(topic);
            try {
                recovered += recoverTopic(streamKey, consumerGroup, consumerName, minIdleTime, batchSize);
            } catch (Throwable t) {
                log.error("Pending recovery 异常 stream={}", streamKey, t);
            }
        }
        return recovered;
    }

    private int recoverTopic(String streamKey, String consumerGroup, String consumerName,
                             Duration minIdleTime, long batchSize) {
        PendingMessages pending = redisTemplate.opsForStream().pending(
                streamKey, consumerGroup, Range.unbounded(), batchSize);

        if (pending == null || pending.isEmpty()) {
            return 0;
        }

        int processed = 0;
        for (PendingMessage pm : pending) {
            Duration elapsed = pm.getElapsedTimeSinceLastDelivery();
            long deliveryCount = pm.getTotalDeliveryCount();
            RecordId id = pm.getId();

            if (elapsed.compareTo(minIdleTime) < 0) {
                // 太年轻：原 consumer 可能仍在处理，跳过
                continue;
            }

            if (deliveryCount >= properties.getMaxDeliveryCount()) {
                // 投递超限 → DLQ
                String payload = readPayloadFromPel(streamKey, consumerGroup, consumerName, id, minIdleTime);
                if (payload != null) {
                    RecordId dlqRecordId = deadLetterPublisher.sendToDlq(streamKey, consumerGroup, id, payload);
                    if (dlqRecordId != null) {
                        // 仅在 DLQ 写成功（已 ACK 原 entry）时计入 processed，避免 runOnce 误报
                        processed++;
                    }
                    // DLQ 写失败：sendToDlq 已保留 PEL，等下一轮 scan 继续；不 processed++
                }
                continue;
            }

            // XCLAIM 到本 consumer 并重投
            int redispatched = claimAndRedispatch(streamKey, consumerGroup, consumerName, id, minIdleTime);
            processed += redispatched;
        }

        return processed;
    }

    /**
     * XCLAIM 仅用于读取 payload（不重新派发；DLQ 转出场景用）
     */
    @SuppressWarnings("unchecked")
    private String readPayloadFromPel(String streamKey, String consumerGroup, String consumerName,
                                      RecordId id, Duration minIdleTime) {
        try {
            List<MapRecord<String, Object, Object>> claimed =
                    (List<MapRecord<String, Object, Object>>) (List<?>)
                            redisTemplate.opsForStream().claim(
                                    streamKey, consumerGroup, consumerName, minIdleTime, id);
            if (claimed == null || claimed.isEmpty()) {
                return null;
            }
            return extractPayload(claimed.get(0));
        } catch (Throwable t) {
            log.error("XCLAIM 读取 payload 失败 stream={} recordId={}", streamKey, id, t);
            return null;
        }
    }

    /**
     * XCLAIM 接管 + 同步 dispatch 给 consumer；成功才 ACK。
     */
    @SuppressWarnings("unchecked")
    private int claimAndRedispatch(String streamKey, String consumerGroup, String consumerName,
                                   RecordId id, Duration minIdleTime) {
        List<MapRecord<String, Object, Object>> claimed;
        try {
            claimed = (List<MapRecord<String, Object, Object>>) (List<?>)
                    redisTemplate.opsForStream().claim(
                            streamKey, consumerGroup, consumerName, minIdleTime, id);
        } catch (Throwable t) {
            log.error("XCLAIM 失败 stream={} recordId={}", streamKey, id, t);
            return 0;
        }

        if (claimed == null || claimed.isEmpty()) {
            return 0;
        }

        int success = 0;
        for (MapRecord<String, Object, Object> rec : claimed) {
            String payload = extractPayload(rec);
            if (payload == null) {
                log.warn("PEL entry payload 为空 stream={} recordId={}", streamKey, rec.getId());
                continue;
            }

            try {
                IntegrationEventData<?> data = deserializer.deserialize(payload, typeResolver);
                if (data.getPayload() == null) {
                    log.warn("Recovery 重投跳过：payload 为 null（TypeResolver 未配置或 topic 未注册）stream={} recordId={}",
                            streamKey, rec.getId());
                    // 不 ACK；留 PEL，下一轮 deliveryCount +1 直到进 DLQ
                    continue;
                }
                // C3a: PEL 重投也须 attach BrokerPosition（与首投一致，否则停-投-续断层）
                RedisReceivedIntegrationEventData positionedData =
                        RedisReceivedIntegrationEventData.from(data, streamKey, rec.getId().toString());
                eventConsumer.consume(positionedData);
                redisTemplate.opsForStream().acknowledge(streamKey, consumerGroup, rec.getId());
                log.info("Recovery 重投成功 stream={} recordId={}", streamKey, rec.getId());
                success++;
            } catch (Throwable t) {
                log.error("Recovery 重投失败，保留 PEL 等待下一轮 stream={} recordId={}",
                        streamKey, rec.getId(), t);
                // 不 ACK，留 PEL；下次 scan 时 deliveryCount 已 +1
            }
        }
        return success;
    }

    /**
     * 从 MapRecord 中提取 payload。
     * <p>
     * ObjectRecord&lt;String, String&gt; 经 {@code add(...)} 写入后，
     * Redis 哈希中只有一个字段，这里取第一个 value entry 作为 payload。
     */
    private static String extractPayload(MapRecord<String, Object, Object> rec) {
        Map<Object, Object> body = rec.getValue();
        if (body == null || body.isEmpty()) {
            return null;
        }
        Object first = body.values().iterator().next();
        return first == null ? null : first.toString();
    }
}
