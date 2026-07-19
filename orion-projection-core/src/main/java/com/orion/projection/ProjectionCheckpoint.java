package com.orion.projection;

/**
 * 异步投影进度位点 SPI（position-based resume，<b>分片维度</b>）。
 *
 * <p>ADR-0006 裁决二定义的三个新增 SPI 之一。复合键 {@code (projection_name, shard)} +
 * {@code lastProcessedPosition}（ADR-0006 §2.7）。{@code shard} = Kafka {@code topic-partition} /
 * Redis stream key--<b>分片维度位点</b>，非全局标量（全局标量在多 partition 下会跳过未处理事件，
 * 2026-07-16 review followup #1 回写）。</p>
 *
 * <p><b>与消费去重正交（ADR-0006 §2.7 三层职责）</b>：checkpoint 仅记「处理到哪」（投影进度/断点续传），
 * <b>不承担</b>「是否重复」--消费 exactly-once 复用既有 {@code received_event} 的 {@code (consumer_id, event_id)}
 * 唯一约束（P2-7，异步投影作为一个 {@code consumer_id} 接入 {@code IntegrationEventHandlerInvoker}）。
 * 投影<b>不自造第四层去重</b>。同步强一致通道不使用 checkpoint。</p>
 *
 * <p><b>位点权威边界</b>（ADR-0006 §2.7）：消费恢复的第一权威是 broker 位点（Kafka consumer group
 * offset / Redis PEL），checkpoint 承担投影侧进度可观测与读存储重放判据，<b>不替代</b> broker 位点--
 * C3a design 阶段须明确两者在「停-投-续」场景的协作次序。</p>
 *
 * <p><b>前向兼容红线 + 两风险</b>：见 {@link Projection} 类级 Javadoc。</p>
 *
 * @see Projection
 * @see ProjectionStore#storeAndCheckpoint
 */
public interface ProjectionCheckpoint {

    /** 投影名（复合键之一，对应 {@link Projection#projectionName}）。 */
    String getProjectionName();

    /** 分片标识（复合键之一，Kafka {@code topic-partition} / Redis stream key）。 */
    String getShard();

    /** 该分片已处理到的最新位点（单调推进）。 */
    long getLastProcessedPosition();
}
