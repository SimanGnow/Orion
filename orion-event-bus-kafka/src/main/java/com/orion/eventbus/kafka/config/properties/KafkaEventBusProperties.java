package com.orion.eventbus.kafka.config.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Kafka EventBus 配置属性（prefix = {@code orion.kafka}）。
 *
 * <p>2.1-K1：仅落骨架字段面（对齐 {@code RedisStreamProperties}），发布/消费/死信逻辑分 K2/K3/K4。
 * Kafka vs Redis Stream 语义差异见
 * [ADR-0005](../../../../../../../../doc/project-refactor-plan/adr/0005-kafka-event-bus-adapter.md) §2.6：
 * 分区保序（{@code partitionKey}）/ consumer group offset + {@code DefaultErrorHandler} 恢复（替 PEL）/
 * {@code MANUAL_IMMEDIATE} ack（替不-ACK-保留-PEL）/ 死信 topic（替 {@code .dlq} stream）/
 * {@code KafkaAdmin} + {@code NewTopic}（默认 {@code autoCreate=false}，替 Redis Stream 自动建流）。
 *
 * <p>配置示例：
 * <pre>
 * orion:
 *   kafka:
 *     bootstrap-servers: localhost:9092
 *     consumer-group: ${spring.application.name}
 *     topic-prefix: ""
 *     topic:
 *       auto-create: false        # 保守默认；Testcontainers / 开发样例显式 true 打开
 *       partitions: 3
 *       replication-factor: 1
 *     dlt-suffix: ".dlt"
 *     max-attempts: 5             # 对齐 redis max-delivery-count=5 / Kafka DefaultErrorHandler
 *     retry-interval-ms: 0        # FixedBackOff 重试间隔（ms），默认 0 无间隔
 *     ack-mode: MANUAL_IMMEDIATE  # 消费成功才 commit offset，失败不 commit
 *     dlt-enabled: true           # DLT 死信 + 重试 error handler（默认 true；false 回退 K3 隐式默认）
 *     auto-offset-reset: earliest # 缺省 earliest；显式设置覆盖 spring.kafka.consumer.auto-offset-reset
 * </pre>
 */
@Data
@ConfigurationProperties(prefix = "orion.kafka")
public class KafkaEventBusProperties {

    /**
     * Kafka bootstrap server 列表。
     * <p>未配置时回退 Spring Boot 标准 {@code spring.kafka.bootstrap-servers} / Kafka 客户端默认。
     */
    private String bootstrapServers;

    /**
     * 消费者组名称。
     * <p>默认使用 {@code spring.application.name}；未配置则回退 {@code "default-service"}
     * （对齐 redis {@code getConsumerGroupOrDefault}）。
     */
    private String consumerGroup;

    /**
     * Topic 前缀，构建完整 topic 名 = {@code {topicPrefix}{topic}}（对齐 redis {@code streamKeyPrefix}）。
     */
    private String topicPrefix = "";

    /**
     * DLT 死信 topic 后缀，实际死信 topic = {@code {topicPrefix}{topic}{dltSuffix}}
     * （对齐 redis {@code .dlq} stream；K4 {@code DeadLetterPublishingRecoverer} 读取）。
     */
    private String dltSuffix = ".dlt";

    /**
     * 消费失败重试上限；超过则投递死信 topic。
     * <p>对齐 redis {@code maxDeliveryCount=5}（语义等价、机制不同：Kafka 由 {@code DefaultErrorHandler}
     * + {@code FixedBackOff} 承载，非 Redis PEL {@code max-delivery-count}）。
     */
    private int maxAttempts = 5;

    /**
     * 重试间隔（毫秒），喂 {@code FixedBackOff(interval, maxAttempts-1)}。
     * <p>默认 {@code 0}（无间隔，对齐 K3 前隐式 {@code FixedBackOff(0,9)}）；可配非零做同步退避。
     * 仅在 listener 抛异常后的重试之间生效，不影响首次投递。
     */
    private long retryIntervalMs = 0;

    /**
     * 消费 ack 模式；默认 {@code MANUAL_IMMEDIATE}--消费成功才 commit offset、失败不 commit
     * （等价 redis「不 ACK 保留 PEL」，见 ADR-0005 §2.6 ack 行）。
     */
    private String ackMode = "MANUAL_IMMEDIATE";

    /**
     * 是否启用 DLT 死信 + 重试 error handler（K4）。默认 {@code true}--消费翼装配时挂
     * {@code DefaultErrorHandler} + {@code DeadLetterPublishingRecoverer}；{@code false} 回退 Spring Kafka
     * 隐式默认（无 DLT，K3 行为）。DLT producer 自建（{@code orion.kafka.bootstrap-servers} || {@code spring.kafka.*}），
     * 不依赖外部 {@code KafkaTemplate} bean，故无 auto-config 排序时序。
     */
    private boolean dltEnabled = true;

    /**
     * DLT producer 的 {@code max.block.ms}（ms，review followup#4）。DLT 发送到缺失 topic 时 {@code KafkaProducer.send()}
     * 阻塞等待 topic metadata，受此控（<b>非</b> recoverer 的 {@code waitForSendResultTimeout}，后者仅在 send() 返回 future 后生效）。
     * 默认 10000（10s）--生产 DLT topic 应存在，缺失时 10s 失败而非默认 60s；IT 显式置小值（如 2000）使失败路径确定。
     */
    private long dltMaxBlockMs = 10000;

    /**
     * 消费起始 offset 策略（{@code auto.offset.reset}：earliest / latest / none）。
     * <p>优先级：本属性显式设置 → 业务 {@code spring.kafka.consumer.auto-offset-reset} → 兜底 {@code earliest}。
     * 兜底 earliest：消费侧晚于发布侧上线时，新 consumer group 首启回放 topic 留存历史、配合 received_event
     * 幂等不重复处理，避免漏事件；注意与 redis 新 group 从 {@code $}（latest）起读语义不同（ADR-0005 §2.6）。
     */
    private String autoOffsetReset;

    /**
     * Topic 创建策略 + 分区/副本（K4 {@code KafkaAdmin} + {@code NewTopic} 装配读取）。
     */
    private Topic topic = new Topic();

    /**
     * 消费者组名称，未配置返回默认值（对齐 redis {@code getConsumerGroupOrDefault}）。
     */
    public String getConsumerGroupOrDefault() {
        return consumerGroup != null && !consumerGroup.isEmpty()
            ? consumerGroup
            : "default-service";
    }

    /**
     * 构建完整 topic 名 = {@code {topicPrefix}{name}}。
     */
    public String buildTopic(String name) {
        return topicPrefix + name;
    }

    /**
     * K4：构建死信 topic 名 = {@code {topicPrefix}{name}{dltSuffix}}。
     */
    public String buildDltTopic(String name) {
        return buildTopic(name) + dltSuffix;
    }

    /**
     * Topic 创建策略（ADR-0005 §2.6 topic 创建行）。
     *
     * <p>{@code autoCreate} 默认 {@code false}（保守默认）--{@code NewTopic} 经 {@code KafkaAdmin}
     * 显式创建 ≠ broker {@code auto.create.topics.enable}，生产默认建 topic 风险偏高；Testcontainers /
     * 开发样例显式 {@code true} 打开，生产可预创建 topic 或显式置 true（ADR-0005 + 本类 Javadoc 均声明此语义）。
     */
    @Data
    public static class Topic {
        /** 是否经 {@code KafkaAdmin} 自动创建业务 topic + DLT topic；默认 {@code false}（保守）。 */
        private boolean autoCreate = false;

        /** 新建 topic 分区数；默认 3。 */
        private int partitions = 3;

        /** 新建 topic 副本因子；默认 1（单 broker / Testcontainers 场景）。 */
        private int replicationFactor = 1;
    }
}
