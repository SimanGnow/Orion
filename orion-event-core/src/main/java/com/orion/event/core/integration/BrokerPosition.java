package com.orion.event.core.integration;

/**
 * Broker 位点（分片 + 位置 + 类型），由 Kafka/Redis 接收侧 adapter 从 ConsumerRecord / Stream entry 构造。
 *
 * <p>C3a（ADR-0006 §2.7）：异步投影 checkpoint 需要 broker 分片 + 位置。本接口在 event-core 接收侧定义
 * （非 orion-api，非 orion-projection-core），保持依赖方向：broker adapter -> event-core <- projection-core。
 * 投影 SPI（{@code com.orion.projection.ProjectionCheckpoint}）不引用本接口；C3a 绑定层从
 * {@link PositionedIntegrationEventData} 取 {@code BrokerPosition}，构造 {@code ProjectionCheckpoint}。</p>
 *
 * @since 2.1-C3a
 */
public interface BrokerPosition {

    /** 分片标识（Kafka {@code kafka:<topic>:<partition>} / Redis {@code redis:<streamKey>}）。 */
    String getShard();

    /** 位点 token（Kafka {@code Long.toString(offset)} / Redis RecordId {@code <毫秒>-<序号>}）。 */
    String getPosition();

    /** 位点类型（Kafka offset / Redis RecordId），用于单调推进比较语义选择。 */
    Kind getKind();

    /** 位点类型枚举。 */
    enum Kind {
        /** Kafka 分区 offset（数值比较，单调递增 long）。 */
        KAFKA_OFFSET,
        /** Redis Stream RecordId（毫秒-序号比较）。 */
        REDIS_RECORD_ID
    }
}
