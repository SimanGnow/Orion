package com.orion.eventbus.redis.config.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Redis Stream 配置属性
 *
 * <p>用于配置 Redis Stream 消费者的相关参数。
 *
 * <p>配置示例：
 * <pre>
 * orion:
 *   redis:
 *     stream:
 *       consumer-group: ${spring.application.name}
 *       stream-key-prefix: event:stream:
 *       consumer-group-prefix: consumer:group:
 *       batch-size: 10
 *       poll-timeout: 1s
 *       max-delivery-count: 5
 *       dlq-suffix: ".dlq"
 *       recovery:
 *         enabled: true
 *         scan-interval-ms: 30000
 *         min-idle-time-ms: 60000
 *         batch-size: 100
 * </pre>
 */
@Data
@ConfigurationProperties(prefix = "orion.redis.stream")
public class RedisStreamProperties {

    /**
     * 消费者组名称
     * <p>默认使用 spring.application.name，如果未配置则使用 "default-service"
     */
    private String consumerGroup;

    /**
     * Stream Key 前缀
     * <p>用于构建完整的 Stream Key，格式：{streamKeyPrefix}{topic}
     */
    private String streamKeyPrefix = "event:stream:";

    /**
     * 消费者组前缀
     * <p>用于构建完整的消费者组名称，格式：{consumerGroupPrefix}{consumerGroup}
     */
    private String consumerGroupPrefix = "consumer:group:";

    /**
     * 批量消费消息数量
     */
    private int batchSize = 10;

    /**
     * 轮询超时时间（秒）
     */
    private int pollTimeoutSeconds = 1;

    /**
     * P0-7: 投递次数上限；超过则消息转 DLQ stream 并 ACK 原 entry。
     */
    private int maxDeliveryCount = 5;

    /**
     * P0-7: DLQ stream 后缀（实际 DLQ key = {streamKey}{dlqSuffix}）。
     */
    private String dlqSuffix = ".dlq";

    /**
     * P0-7: PEL 恢复调度器配置。
     */
    private Recovery recovery = new Recovery();

    /**
     * 获取完整的消费者组名称
     */
    public String getFullConsumerGroup() {
        return consumerGroupPrefix + getConsumerGroupOrDefault();
    }

    /**
     * 获取消费者组名称，如果未配置则返回默认值
     */
    public String getConsumerGroupOrDefault() {
        return consumerGroup != null && !consumerGroup.isEmpty()
            ? consumerGroup
            : "default-service";
    }

    /**
     * 构建完整的 Stream Key
     */
    public String buildStreamKey(String topic) {
        return streamKeyPrefix + topic;
    }

    /**
     * P0-7: 构建 DLQ Stream Key
     */
    public String buildDlqStreamKey(String topic) {
        return buildStreamKey(topic) + dlqSuffix;
    }

    /**
     * 构建消费者名称
     */
    public String buildConsumerName(String topic) {
        return getConsumerGroupOrDefault() + "-" + topic;
    }

    /**
     * PEL 恢复调度器配置。
     * <p>对齐 09-execution-plan.md §P0-7：独立调度，扫描 idle 时间过长的 pending entry，
     * 通过 XCLAIM 接管并重新投递；投递次数超限则转 DLQ。
     */
    @Data
    public static class Recovery {
        /** 是否启用 PEL 恢复调度（默认开启；业务方可关闭获得退路） */
        private boolean enabled = true;

        /** 扫描周期（毫秒），默认 30s */
        private long scanIntervalMs = 30_000;

        /** 仅恢复 idle 超过该时长的 entry，避免与活跃 consumer 抢消息；默认 60s */
        private long minIdleTimeMs = 60_000;

        /** 每次最多接管的 entry 数；默认 100 */
        private int batchSize = 100;
    }
}
