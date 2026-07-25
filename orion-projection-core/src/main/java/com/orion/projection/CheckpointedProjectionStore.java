package com.orion.projection;

/**
 * 异步写 + checkpoint 提交持久化契约（异步通道）--{@link ProjectionStore} 端口家族的异步子接口。
 *
 * <p><b>已过时（2026-07-22 C3a 回写）</b>：被 {@link ProjectionCheckpointStore}（checkpoint-only）取代。
 * C3a 异步通道用 {@code projection.on()} + {@code checkpointStore.checkpoint()}：
 * 同一 JPA 资源路径下与 received_event 同事务闭合；Mongo 等异构读模型最终一致（C3b）。
 * 不再需要 {@code storeAndCheckpoint(T, checkpoint)} 原子写读模型 + checkpoint（projection.on 已写读模型）。
 * 保留接口不删（C1 兼容），C3a+ 不使用。</p>
 *
 * @deprecated 被 {@link ProjectionCheckpointStore} 取代（C3a ADR-0006 §2.2 2026-07-22 回写）。
 * @param <T> 读模型变更载体（业务定义的读模型实体/变更类型）
 * @see ProjectionStore
 * @see ProjectionCheckpoint
 * @see ProjectionCheckpointStore
 */
@Deprecated(forRemoval = false, since = "2.1-C3a")
public interface CheckpointedProjectionStore<T> extends ProjectionStore<T> {

    /**
     * 持久化读模型变更并原子提交 {@link ProjectionCheckpoint} 位点。
     *
     * <p>写与位点提交须原子（同事务或等价原子操作），以保证断点续传不丢不重（ADR-0006 §2.7）。
     * <b>位点单调推进守卫由实现承载</b>--按 broker 特定位点语义比较（见 {@link ProjectionCheckpoint}
     * 类级 Javadoc：Kafka offset 数值比较 / Redis Stream RecordId 毫秒-序号比较），新位点不大于已记录
     * 位点时拒绝回退写。</p>
     *
     * @param readModelChange 读模型变更
     * @param checkpoint       待提交的位点（分片维度，{@code (projection_name, shard)}）
     */
    void storeAndCheckpoint(T readModelChange, ProjectionCheckpoint checkpoint);
}
