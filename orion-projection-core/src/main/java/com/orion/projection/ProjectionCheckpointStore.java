package com.orion.projection;

/**
 * Checkpoint-only 投影位点仓储端口（C3a，ADR-0006 §2.2 四个新增 SPI 之一）。
 *
 * <p><b>取代 {@link CheckpointedProjectionStore}</b>（@Deprecated，C1 兼容不删）：
 * C3a 异步通道用 {@link Projection#on} 写读模型（投影自持 store）+ 本端口 {@code checkpoint()}
 * 提交位点，两步同事务闭合（invoker @Transactional）。不再使用 {@code storeAndCheckpoint(T, ...)}。
 * C3a+ 仅用本端口，不并存两套异步 Store。</p>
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
