package com.orion.redis.bus;

import com.orion.redis.config.properties.RedisStreamProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.stream.ObjectRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * DLQ（Dead Letter Queue）发布器。
 * <p>
 * P0-7: 当一条消息在原 stream 上的投递次数超过 {@code maxDeliveryCount} 时，
 * 由 {@link RedisStreamPendingRecoveryScheduler} 调用本类把消息转入 {@code {streamKey}.dlq}
 * stream，并 {@code XACK} 原 entry 终止重试循环。
 * <p>
 * 业务侧可对 DLQ stream 起独立 listener 做人工干预 / 持久化 / 告警，本类不做这部分。
 */
@Slf4j
@RequiredArgsConstructor
public class DeadLetterPublisher {

    private final StringRedisTemplate redisTemplate;
    private final RedisStreamProperties properties;

    /**
     * 把指定 entry 从原 stream 转入 DLQ，并 ACK 原 entry。
     *
     * @param originalStreamKey 原 stream key（不含 dlq 后缀）
     * @param consumerGroup     消费者组（用于 XACK）
     * @param recordId          原 entry recordId
     * @param payload           entry 内容（已从 PEL 读出的 value）
     * @return DLQ stream 内的新 recordId（写入失败返回 null）
     */
    public RecordId sendToDlq(String originalStreamKey, String consumerGroup, RecordId recordId, String payload) {
        String dlqKey = originalStreamKey + properties.getDlqSuffix();
        RecordId dlqRecordId = null;
        try {
            ObjectRecord<String, String> dlqRecord = StreamRecords
                    .objectBacked(payload)
                    .withStreamKey(dlqKey);
            dlqRecordId = redisTemplate.opsForStream().add(dlqRecord);
            log.warn("消息已转入 DLQ stream={} originalStream={} originalRecordId={} dlqRecordId={}",
                    dlqKey, originalStreamKey, recordId, dlqRecordId);
        } catch (Throwable t) {
            log.error("DLQ 写入失败 dlqKey={} originalStream={} recordId={}",
                    dlqKey, originalStreamKey, recordId, t);
            // 写入失败仍尝试 XACK 避免无限重投；下游可通过原 stream 的 PEL 历史发现孤儿消息
        }

        try {
            redisTemplate.opsForStream().acknowledge(originalStreamKey, consumerGroup, recordId);
        } catch (Throwable t) {
            log.error("XACK 失败（DLQ 转出后）originalStream={} group={} recordId={}",
                    originalStreamKey, consumerGroup, recordId, t);
        }

        return dlqRecordId;
    }
}
