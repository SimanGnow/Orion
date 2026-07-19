package com.orion.projection;

/**
 * 异步写 + checkpoint 提交持久化契约（异步通道）--{@link ProjectionStore} 端口家族的异步子接口。
 *
 * <p>{@code DISTRIBUTED} 或 {@code LOCAL_FIRST} 的 Redis 腿，经 broker 消费（异步通道）：投影写异库，与 {@link ProjectionCheckpoint}
 * 位点提交原子化（断点续传，ADR-0006 §2.7）。由 C3a 异库 JPA 实现承载。</p>
 *
 * @param <T> 读模型变更载体（业务定义的读模型实体/变更类型）
 * @see ProjectionStore
 * @see ProjectionCheckpoint
 */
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
