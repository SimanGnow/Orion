package com.orion.eventbus.redis;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.eventbus.redis.codec.GsonEventJsonCodec;
import com.orion.eventbus.redis.codec.IntegrationEventDeserializer;
import com.orion.eventbus.redis.codec.RedisReceivedIntegrationEventData;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.stream.ObjectRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.StreamListener;

/**
 * Redis Stream 集成事件 listener。
 * <p>
 * P0-7 起：使用<b>手动 ACK</b> 模式（配套 {@code container.receive(...)} 而非 receiveAutoAck）。
 * <ul>
 *   <li>消费成功 → {@code XACK} 该 entry，从 PEL 移除</li>
 *   <li>消费抛异常 → 不 ACK，entry 保留在 PEL，由 {@link RedisStreamPendingRecoveryScheduler}
 *       周期 {@code XCLAIM} 接管重投；投递次数超限则转 DLQ。</li>
 * </ul>
 * <p>
 * P0-7 P1 修复（review followup）：通过 {@link IntegrationEventTypeResolver}（可选）反序列化得到
 * typed {@link com.orion.core.event.integration.IntegrationEvent} payload，让
 * {@code IntegrationEventHandlerInvoker} 能基于 payload.getClass() 派发到 typed handler；
 * 若无法解析 typed payload，则保留 PEL 交由 recovery / DLQ 兜底。
 */
@Slf4j
@RequiredArgsConstructor
public class RedisStreamListener implements StreamListener<String, ObjectRecord<String, String>> {

    private final IntegrationEventConsumer eventConsumer;
    private final StringRedisTemplate redisTemplate;
    private final RedisStreamProperties properties;
    /** 可选；缺失时 payload 为 null，handler 不会被派发，listener 会记 ERROR 让运维感知 */
    private final IntegrationEventTypeResolver typeResolver;
    /** P2-8 followup [P1]：注入的反序列化器（持装配的 EventJsonCodec），替代原 static 工具内硬编码的 codec。 */
    private final IntegrationEventDeserializer deserializer;

    /**
     * @deprecated 兼容旧 4 参签名；SR-2 退役旧 Redis 聚合壳后，仓内仅剩 RedisStreamRecoveryIT /
     *             RedisReplayIdempotencyIT 两处直接构造调用（SR-3a 删除本构造器时须一并改造）。默认注入无升级链的
     *             {@link GsonEventJsonCodec}。生产装配走 {@link #RedisStreamListener(IntegrationEventConsumer,
     *             StringRedisTemplate, RedisStreamProperties, IntegrationEventTypeResolver, IntegrationEventDeserializer)}
     *             以使用配置的 codec bean。
     */
    @Deprecated
    public RedisStreamListener(IntegrationEventConsumer eventConsumer,
                               StringRedisTemplate redisTemplate,
                               RedisStreamProperties properties,
                               IntegrationEventTypeResolver typeResolver) {
        this(eventConsumer, redisTemplate, properties, typeResolver,
                new IntegrationEventDeserializer(new GsonEventJsonCodec()));
    }

    @Override
    public void onMessage(ObjectRecord<String, String> message) {
        String streamKey = message.getStream();
        RecordId recordId = message.getId();
        String value = message.getValue();
        String consumerGroup = properties.getFullConsumerGroup();

        IntegrationEventData<?> integrationEventData;
        try {
            integrationEventData = deserializer.deserialize(value, typeResolver);
        } catch (Throwable t) {
            // 数据解析过程出现异常：不 ACK，保留 PEL，让 recovery 按 deliveryCount 兜底转 DLQ。
            // 这覆盖 eventId/topic 字段类型错误、TypeResolver 异常等无法 typed dispatch 的坏数据。
            log.error("集成事件解析异常，保留 PEL 等待 recovery → DLQ stream={} recordId={} payload={}",
                    streamKey, recordId, value, t);
            return;
        }

        if (integrationEventData.getPayload() == null) {
            // 未配置 TypeResolver 或 topic 未注册（含 manual topics 配置场景）：
            // handler 不可派发；<b>不 ACK</b>，保留 PEL 让 recovery 兜底 → 最终经 maxDeliveryCount 进 DLQ；
            // 这样运维能在 DLQ 看到「类型解析失败」的真实事件，而不是静默吞掉。
            log.error("集成事件 payload 为 null（TypeResolver 未配置或 topic 未注册），保留 PEL 等待 recovery → DLQ "
                            + "stream={} recordId={} topic={} eventId={}",
                    streamKey, recordId, integrationEventData.getTopic(), integrationEventData.getEventId());
            return;
        }

        try {
            // C3a: attach BrokerPosition（shard = redis:<streamKey>，position = RecordId）
            RedisReceivedIntegrationEventData positionedData =
                    RedisReceivedIntegrationEventData.from(integrationEventData, streamKey, recordId.toString());
            eventConsumer.consume(positionedData);
            // P0-7: 成功才 ACK
            ackQuietly(streamKey, consumerGroup, recordId);
        } catch (Throwable t) {
            // P0-7: 不 ACK，entry 保留 PEL，由 RedisStreamPendingRecoveryScheduler 周期接管重投
            log.error("集成事件消费失败，保留 PEL Topic=[{}] EventId={} recordId={}",
                    integrationEventData.getTopic(),
                    integrationEventData.getEventId(),
                    recordId, t);
        }
    }

    private void ackQuietly(String streamKey, String consumerGroup, RecordId recordId) {
        try {
            redisTemplate.opsForStream().acknowledge(streamKey, consumerGroup, recordId);
        } catch (Throwable t) {
            log.error("XACK 失败 stream={} group={} recordId={}", streamKey, consumerGroup, recordId, t);
        }
    }
}
