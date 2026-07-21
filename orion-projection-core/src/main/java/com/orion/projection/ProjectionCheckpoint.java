package com.orion.projection;

/**
 * 异步投影进度位点 SPI（position-based resume，<b>分片维度</b>）。
 *
 * <p>ADR-0006 裁决二定义的三个新增 SPI 之一。复合键 {@code (projection_name, shard)} +
 * {@code lastProcessedPosition}（ADR-0006 §2.7）。{@code shard} = Kafka {@code topic-partition} /
 * Redis stream key--<b>分片维度位点</b>，非全局标量（全局标量在多 partition 下会跳过未处理事件，
 * 2026-07-16 review followup #1 回写）。</p>
 *
 * <p><b>位点类型 = 不透明 broker 特定 token（{@code String}，非数值标量）</b>（review followup #1 修正：
 * 原 {@code long} 无法无损承载 Redis Stream RecordId--见 {@link #getLastProcessedPosition()}）：
 * Kafka 分区 offset（{@code Long.toString(offset)}）/ Redis Stream RecordId（{@code <毫秒>-<序号>}，
 * Redis 7+ 可为任意字符串）。SPI <b>不假设数值语义</b>；<b>单调推进比较由实现按 broker 语义承载</b>
 * （Kafka offset 数值比较 / Redis RecordId 毫秒-序号比较），新位点不大于已记录位点时拒绝回退写
 * （ADR-0006 §2.7「实现须加单调推进守卫」）。checkpoint 仅记「处理到哪」，<b>不替代</b> broker 位点
 * （消费恢复第一权威，见下「位点权威边界」）。</p>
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
 * @see CheckpointedProjectionStore#storeAndCheckpoint
 */
public interface ProjectionCheckpoint {

    /** 投影名（复合键之一，对应 {@link Projection#projectionName}）。 */
    String getProjectionName();

    /**
     * 分片标识（复合键之一）。
     *
     * <p><b>硬约束（C3a design baseline 裁决 A）</b>：shard 必须带 scheme 前缀，格式
     * {@code <scheme>:<broker-specific>}。JpaProjectionCheckpointStore 根据 scheme 选择 comparator：
     * <ul>
     *   <li>Kafka: {@code kafka:<topic>:<partition>} -- comparator = long offset 数值比较</li>
     *   <li>Redis: {@code redis:<streamKey>} -- comparator = RecordId 毫秒-序号比较</li>
     * </ul>
     * BrokerPosition.kind 用于 adapter 构造期自校验（kind=KAFKA_OFFSET 时 shard 必须 {@code kafka:} 前缀；
     * REDIS_RECORD_ID 时必须 {@code redis:} 前缀）。ProjectionCheckpoint SPI 本身不携带 kind--
     * scheme 前缀是 shard 约定，非 SPI 字段。</p>
     */
    String getShard();

    /**
     * 该分片已处理到的最新位点（<b>不透明 broker 特定 token，非数值标量</b>）。
     *
     * <p>取值（review followup #1：原 {@code long} 无法无损承载 Redis Stream RecordId，改为 {@code String}）：</p>
     * <ul>
     *   <li>Kafka = 分区 offset（{@code Long.toString(offset)}）</li>
     *   <li>Redis Stream = RecordId（{@code "<unix-毫秒>-<序号>"}；Redis 7+ 可为任意字符串 id）</li>
     * </ul>
     * <p>单调推进比较由实现按 broker 语义承载（见类级 Javadoc），SPI 不假设数值语义。</p>
     *
     * @return 位点 token（非 null）
     */
    String getLastProcessedPosition();
}
