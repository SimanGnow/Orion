package com.orion.redis.config.properties;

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
     * 获取完整的消费者组名称
     *
     * @return 消费者组名称
     */
    public String getFullConsumerGroup() {
        return consumerGroupPrefix + getConsumerGroupOrDefault();
    }

    /**
     * 获取消费者组名称，如果未配置则返回默认值
     *
     * @return 消费者组名称
     */
    public String getConsumerGroupOrDefault() {
        return consumerGroup != null && !consumerGroup.isEmpty()
            ? consumerGroup
            : "default-service";
    }

    /**
     * 构建完整的 Stream Key
     *
     * @param topic 主题名称
     * @return 完整的 Stream Key
     */
    public String buildStreamKey(String topic) {
        return streamKeyPrefix + topic;
    }

    /**
     * 构建消费者名称
     *
     * @param topic 主题名称
     * @return 消费者名称
     */
    public String buildConsumerName(String topic) {
        return getConsumerGroupOrDefault() + "-" + topic;
    }
}