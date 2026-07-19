package com.orion.projection;

/**
 * 读模型持久化端口 SPI（通道无关）。
 *
 * <p>ADR-0006 裁决二定义的三个新增 SPI 之一。承载两种持久化契约（ADR-0006 §2.2/§2.6），由 delivery
 * 语义决定走哪种：</p>
 *
 * <ul>
 *   <li><b>同事务写</b>（同步通道，{@code delivery=LOCAL} + {@code local.durable}）：投影写与写模型
 *       <b>同事务</b>，命令提交即读模型可见，投影失败回滚写模型。不提交 checkpoint（同步强一致通道
 *       不用位点续传）。今日<b>无此路径</b>--现状 {@code @ProjectionProcess} 投影经
 *       {@code EventPublisherListener}（{@code @TransactionalEventListener} AFTER_COMMIT +
 *       {@code REQUIRES_NEW}）在提交后新事务执行；C2 经新增 opt-in 派发缝承载同事务语义（ADR-0006 §2.6
 *       2026-07-16 回写：既有投影保留 AFTER_COMMIT 语义零行为变更，同事务强一致是 C2 新增显式 opt-in 缝）。</li>
 *   <li><b>异步写 + checkpoint 提交</b>（异步通道，{@code delivery=LOCAL_FIRST} / {@code DISTRIBUTED}）：
 *       投影写异库，与 {@link ProjectionCheckpoint} 位点提交原子化（断点续传，ADR-0006 §2.7）。</li>
 * </ul>
 *
 * <p>读模型表由使用方业务定义，框架不预置具体表（C2 同库 / C3a 异库 JPA 实现承载具体实体）。</p>
 *
 * <p><b>不做 rebuild（ADR-0006 §2.5 硬约束）</b>：本端口<b>不预留</b> {@code rebuild(from)} 接口--
 * Orion 无 event store、已发布事件无回放真相源，预留无法实现的接口是伪抽象。本期能力边界 = 向前不丢不重
 * （§2.7 幂等 + 位点）+ 断点续传（checkpoint），不含从零重放历史。C6b Fidelity IT 须对此做显式断言。</p>
 *
 * <p><b>前向兼容红线 + 两风险</b>：见 {@link Projection} 类级 Javadoc（红线 1 同样适用于本接口）。</p>
 *
 * @param <T> 读模型变更载体（业务定义的读模型实体/变更类型）
 * @see Projection
 * @see ProjectionCheckpoint
 */
public interface ProjectionStore<T> {

    /**
     * 同事务写契约（同步通道）：在当前命令事务内持久化读模型变更，无 checkpoint。
     *
     * <p>事务边界由绑定层保证（与写模型同事务）；投影实现于 {@link Projection#on} 内调用本方法。</p>
     *
     * @param readModelChange 读模型变更
     */
    void storeInTransaction(T readModelChange);

    /**
     * 异步写 + checkpoint 提交契约（异步通道）：持久化读模型变更并原子提交 {@link ProjectionCheckpoint} 位点。
     *
     * <p>写与位点提交须原子（同事务或等价原子操作），以保证断点续传不丢不重（ADR-0006 §2.7）。
     * 位点单调推进守卫由实现承载（新位点 ≤ 已记录位点时拒绝回退写）。</p>
     *
     * @param readModelChange 读模型变更
     * @param checkpoint       待提交的位点（分片维度，{@code (projection_name, shard)}）
     */
    void storeAndCheckpoint(T readModelChange, ProjectionCheckpoint checkpoint);
}
