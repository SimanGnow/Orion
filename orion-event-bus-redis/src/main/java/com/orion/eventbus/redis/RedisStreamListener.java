package com.orion.eventbus.redis;

import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.eventbus.redis.codec.RedisReceivedEventDeserializer;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.stream.ObjectRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.StreamListener;

/**
 * Redis Stream neutral event listener.
 * <p>
 * P0-7 起：使用<b>手动 ACK</b> 模式（配套 {@code container.receive(...)} 而非 receiveAutoAck）。
 * <ul>
 *   <li>消费成功 → {@code XACK} 该 entry，从 PEL 移除</li>
 *   <li>消费抛异常 → 不 ACK，entry 保留在 PEL，由 {@link RedisStreamPendingRecoveryScheduler}
 *       周期 {@code XCLAIM} 接管重投；投递次数超限则转 DLQ。</li>
 * </ul>
 * <p>
 * Canonical envelopes are decoded directly into the neutral {@code DomainEvent} boundary. The
 * optional {@link IntegrationEventTypeResolver} exists only for the temporary marker-absent
 * legacy branch; an undecodable record remains in PEL for recovery/DLQ handling.
 */
@Slf4j
@RequiredArgsConstructor
public class RedisStreamListener implements StreamListener<String, ObjectRecord<String, String>> {

    private final ReceivedEventConsumer eventConsumer;
    private final StringRedisTemplate redisTemplate;
    private final RedisStreamProperties properties;
    /** Temporary legacy topic-to-type resolver; canonical decode never calls it. */
    private final IntegrationEventTypeResolver typeResolver;
    /** Strict canonical decoder plus temporary legacy normalization seam. */
    private final RedisReceivedEventDeserializer deserializer;

    @Override
    public void onMessage(ObjectRecord<String, String> message) {
        String streamKey = message.getStream();
        RecordId recordId = message.getId();
        String value = message.getValue();
        String consumerGroup = properties.getFullConsumerGroup();

        ReceivedEventEnvelope<?> eventData;
        try {
            eventData = deserializer.deserialize(value, streamKey, recordId.toString(), typeResolver);
        } catch (Throwable t) {
            // 数据解析过程出现异常：不 ACK，保留 PEL，让 recovery 按 deliveryCount 兜底转 DLQ。
            // 这覆盖 eventId/topic 字段类型错误、TypeResolver 异常等无法 typed dispatch 的坏数据。
            log.error("集成事件解析异常，保留 PEL 等待 recovery → DLQ stream={} recordId={} payload={}",
                    streamKey, recordId, value, t);
            return;
        }

        try {
            eventConsumer.consume(eventData);
            // P0-7: 成功才 ACK
            ackQuietly(streamKey, consumerGroup, recordId);
        } catch (Throwable t) {
            // P0-7: 不 ACK，entry 保留 PEL，由 RedisStreamPendingRecoveryScheduler 周期接管重投
            log.error("集成事件消费失败，保留 PEL Topic=[{}] EventId={} recordId={}",
                    eventData.topic(),
                    eventData.eventId(),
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
