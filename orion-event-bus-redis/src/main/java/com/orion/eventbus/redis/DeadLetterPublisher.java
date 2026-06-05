package com.orion.eventbus.redis;

import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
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
     * <p>
     * P1 修复（review followup）：DLQ 写入与原 ACK 不是真原子；必须保证 DLQ 写成功才能 ACK
     * 原消息，否则会出现「消息既不在原 stream 又不在 DLQ」的丢失场景。当前实现：
     * <ul>
     *   <li>DLQ XADD 失败 → 返回 null，<b>不 ACK</b>，原消息保留 PEL 等下一轮 recovery 重试</li>
     *   <li>DLQ XADD 成功 → XACK 原 entry；XACK 本身失败也只记 ERROR（DLQ 已存数据，下一轮 scan 检测到原 PEL 会重新尝试，重复进 DLQ 风险可接受）</li>
     * </ul>
     *
     * @param originalStreamKey 原 stream key（不含 dlq 后缀）
     * @param consumerGroup     消费者组（用于 XACK）
     * @param recordId          原 entry recordId
     * @param payload           entry 内容（已从 PEL 读出的 value）
     * @return DLQ stream 内的新 recordId；DLQ 写入失败时返回 null，调用方应保留 PEL
     */
    public RecordId sendToDlq(String originalStreamKey, String consumerGroup, RecordId recordId, String payload) {
        String dlqKey = originalStreamKey + properties.getDlqSuffix();

        RecordId dlqRecordId;
        try {
            ObjectRecord<String, String> dlqRecord = StreamRecords
                    .objectBacked(payload)
                    .withStreamKey(dlqKey);
            dlqRecordId = redisTemplate.opsForStream().add(dlqRecord);
        } catch (Throwable t) {
            // 关键修复：DLQ 写失败 → 不 ACK 原消息，保留 PEL，下一轮 recovery 继续尝试
            log.error("DLQ 写入失败，保留 PEL 等下一轮重试 dlqKey={} originalStream={} recordId={}",
                    dlqKey, originalStreamKey, recordId, t);
            return null;
        }
        log.warn("消息已转入 DLQ stream={} originalStream={} originalRecordId={} dlqRecordId={}",
                dlqKey, originalStreamKey, recordId, dlqRecordId);

        // DLQ 写成功，安全 ACK 原 entry
        try {
            redisTemplate.opsForStream().acknowledge(originalStreamKey, consumerGroup, recordId);
        } catch (Throwable t) {
            // 极小概率：DLQ 已存数据但 ACK 失败 → 下一轮 scan 会再次进入 DLQ（重复 dlqRecordId）。
            // 业务侧 DLQ 处理器需带幂等；选择记日志告警而非抛出，确保 recovery 调度链路不中断
            log.error("XACK 失败（DLQ 已写入），下一轮可能产生重复 DLQ 记录 originalStream={} group={} recordId={}",
                    originalStreamKey, consumerGroup, recordId, t);
        }

        return dlqRecordId;
    }
}
