package com.orion.projection;

/**
 * Checkpoint-only 投影位点仓储端口（C3a）。
 *
 * <p>与 {@link CheckpointedProjectionStore}（read model + checkpoint 原子写）互补：
 * 当读模型由 {@link Projection#on} 经投影自持 store 写入（如 {@code JpaProjectionStore.storeInTransaction}），
 * checkpoint 由本端口独立提交（同事务，但非同 store 调用）。两者在同一 invoker 事务内闭合。</p>
 *
 * <p><b>单调推进守卫</b>由实现承载（ADR-0006 §2.7）：按 shard scheme 前缀选择 comparator
 *（{@code kafka:} -> long offset 比较 / {@code redis:} -> RecordId 毫秒-序号比较），
 * 新位点不大于已记录位点时拒绝回退写。</p>
 *
 * @since 2.1-C3a
 * @see ProjectionCheckpoint
 */
public interface ProjectionCheckpointStore {

    /**
     * 提交 checkpoint（同事务内，由 invoker @Transactional 保证原子）。
     *
     * <p>实现须加单调推进守卫：新位点 ≤ 已记录位点时抛 {@link IllegalStateException}（回退写拒绝）。</p>
     *
     * @param checkpoint 待提交的位点（分片维度，{@code (projection_name, shard)}）
     * @throws IllegalStateException 位点回退（新 ≤ 已记录）
     */
    void checkpoint(ProjectionCheckpoint checkpoint);
}
