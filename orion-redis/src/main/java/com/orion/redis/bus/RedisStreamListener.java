package com.orion.redis.bus;

import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEventConsumer;
import com.orion.core.event.integration.IntegrationEventDeserializer;
import com.orion.core.event.integration.IntegrationEventTypeResolver;
import com.orion.redis.config.properties.RedisStreamProperties;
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
 * 否则消息会被默认 consumer「null payload」分支静默 ACK 丢弃。
 */
@Slf4j
@RequiredArgsConstructor
public class RedisStreamListener implements StreamListener<String, ObjectRecord<String, String>> {

    private final IntegrationEventConsumer eventConsumer;
    private final StringRedisTemplate redisTemplate;
    private final RedisStreamProperties properties;
    /** 可选；缺失时 payload 为 null，handler 不会被派发，listener 会记 ERROR 让运维感知 */
    private final IntegrationEventTypeResolver typeResolver;

    @Override
    public void onMessage(ObjectRecord<String, String> message) {
        String streamKey = message.getStream();
        RecordId recordId = message.getId();
        String value = message.getValue();
        String consumerGroup = properties.getFullConsumerGroup();

        IntegrationEventData<?> integrationEventData;
        try {
            integrationEventData = IntegrationEventDeserializer.deserialize(value, typeResolver);
        } catch (Throwable t) {
            // 数据解析失败：直接 ACK 避免无限重投（坏数据应进 DLQ；此处选择丢弃 + ERROR 日志，简化处理）
            log.error("集成事件解析失败，已 ACK 丢弃 stream={} recordId={} payload={}",
                    streamKey, recordId, value, t);
            ackQuietly(streamKey, consumerGroup, recordId);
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
            eventConsumer.consume(integrationEventData);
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
