package com.orion.projection;

/**
 * 读模型持久化端口 SPI 家族（通道无关）。
 *
 * <p>ADR-0006 裁决二定义的三个新增 SPI 之一。承载两种持久化契约（ADR-0006 §2.2/§2.6），按
 * <b>接口隔离（ISP）</b>分由两个子接口承载（review followup #1 拆分--原两契约同居一接口，C2/C3a 各
 * 只支持其一，另一方法只能抛 {@code UnsupportedOperationException}，违反 ISP 并制造无效契约）：</p>
 *
 * <ul>
 *   <li>{@link TransactionalProjectionStore}--<b>同事务写</b>（同步通道：{@code LOCAL} 或 {@code LOCAL_FIRST} 的 local 腿，绑定 {@code IN_TRANSACTION}）
 *       投影写与写模型同事务，命令提交即读模型可见，投影失败回滚写模型。
 *       不提交 checkpoint。今日<b>无此路径</b>--现状 {@code @ProjectionProcess} 投影经
 *       {@code EventPublisherListener}（{@code @TransactionalEventListener} AFTER_COMMIT +
 *       {@code REQUIRES_NEW}）在提交后新事务执行；C2 经新增 opt-in 派发缝承载同事务语义
 *       （ADR-0006 §2.6 2026-07-16 回写：既有投影保留 AFTER_COMMIT 语义零行为变更，同事务强一致是
 *       C2 新增显式 opt-in 缝）。</li>
 *   <li>{@link CheckpointedProjectionStore}--<b>异步写 + checkpoint 提交</b>（异步通道，
 *       {@code DISTRIBUTED} 或 {@code LOCAL_FIRST} 的 Redis 腿，经 broker 消费）：投影写异库，与 {@link ProjectionCheckpoint}
 *       位点提交原子化（断点续传，ADR-0006 §2.7）。</li>
 * </ul>
 *
 * <p>本接口作为端口<b>家族标记</b>（无契约方法）--两个子接口均 {@code extends ProjectionStore<T>}，
 * 归同一 bean 家族，供 C5 自动装配 {@code @ConditionalOnMissingBean(ProjectionStore.class)} 兜让
 * （用户自定义任一子接口实现均覆盖默认）。各通道实现只实现其支持的契约子接口，不被迫实现另一契约。</p>
 *
 * <p>读模型表由使用方业务定义，框架不预置具体表（C2 同库 / C3a 异库 JPA 实现承载具体实体）。</p>
 *
 * <p><b>不做 rebuild（ADR-0006 §2.5 硬约束）</b>：本端口家族<b>不预留</b> {@code rebuild(from)} 接口--
 * Orion 无 event store、已发布事件无回放真相源，预留无法实现的接口是伪抽象。能力边界 = 向前不丢不重
 * （§2.7 幂等 + 位点）+ 断点续传（checkpoint），不含从零重放历史。C6b Fidelity IT 须对此做显式断言。</p>
 *
 * <p><b>前向兼容红线 + 两风险</b>：见 {@link Projection} 类级 Javadoc（红线 1 同样适用于本端口家族）。</p>
 *
 * @param <T> 读模型变更载体（业务定义的读模型实体/变更类型）
 * @see TransactionalProjectionStore
 * @see CheckpointedProjectionStore
 * @see ProjectionCheckpoint
 */
public interface ProjectionStore<T> {
}
