package com.orion.projection;

/**
 * 读模型持久化端口 SPI 家族（通道无关）。
 *
 * <p>ADR-0006 裁决二定义的新增 SPI 之一。家族标记接口（无契约方法），子接口承载具体契约：</p>
 *
 * <ul>
 *   <li>{@link TransactionalProjectionStore}--<b>同事务写</b>（同步通道，C2 实现）。
 *       投影写与写模型同事务，投影失败回滚写模型。不提交 checkpoint。</li>
 *   <li><b>异步通道</b>（C3a / C3b）：读模型经 {@link Projection#on} 自持 store 写入；checkpoint 经
 *       {@link ProjectionCheckpointStore#checkpoint} 独立提交（invoker {@code @Transactional}）。
 *       <b>同一 JPA 资源路径</b>：read model + received_event + checkpoint 同事务闭合（C3a 强一致）。
 *       <b>Mongo 等异构读模型</b>：写不参与 JPA 事务，最终一致 + 幂等 upsert（C3b）。
 *       <b>不再使用 {@link CheckpointedProjectionStore}</b>（@Deprecated，被 ProjectionCheckpointStore 取代）。</li>
 * </ul>
 *
 * <p>本接口作为端口<b>家族标记</b>--{@link TransactionalProjectionStore} {@code extends ProjectionStore<T>}（同步通道）；
 *       {@link ProjectionCheckpointStore} 为独立接口（异步通道，不 extends ProjectionStore），供 C5 自动装配条件（{@code @ConditionalOnMissingBean} 须分别对 {@code TransactionalProjectionStore} 和
 *       {@code ProjectionCheckpointStore} 设条件，因后者不 extends 前者；不能共用 {@code ProjectionStore.class} 条件）。</p>
 *
 * @param <T> 读模型变更载体（业务定义的读模型实体/变更类型）
 * @see TransactionalProjectionStore
 * @see ProjectionCheckpointStore
 * @see ProjectionCheckpoint
 *
 * <p>读模型表由使用方业务定义，框架不预置具体表（C2 同库 / C3a 异库 JPA 实现承载具体实体）。</p>
 *
 * <p><b>不做 rebuild（ADR-0006 §2.5 硬约束）</b>：本端口家族<b>不预留</b> {@code rebuild(from)} 接口--
 * Orion 无 event store、已发布事件无回放真相源，预留无法实现的接口是伪抽象。能力边界 = 向前不丢不重
 * （§2.7 幂等 + 位点）+ 断点续传（checkpoint），不含从零重放历史。C6b Fidelity IT 须对此做显式断言。</p>
 *
 * <p><b>前向兼容红线 + 两风险</b>：见 {@link Projection} 类级 Javadoc（红线 1 同样适用于本端口家族）。</p>
 *
 */
public interface ProjectionStore<T> {
}
