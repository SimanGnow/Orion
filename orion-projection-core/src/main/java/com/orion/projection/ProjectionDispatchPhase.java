package com.orion.projection;

/**
 * 本地投影派发时序（C2 新增，ADR-0006 §2.6 <b>轴二</b>）--决定本地投影<b>何时执行</b>，与 {@code Delivery}（投递到哪里）正交。
 *
 * <p><b>两条正交轴</b>（ADR-0006 §2.6，2026-07-19 C2 design baseline 回写）：</p>
 * <ul>
 *   <li><b>轴一 · Delivery</b>（{@code com.orion.api.event.Delivery}，ADR-0002 §2.3）--投递到哪里：
 *       {@code LOCAL}={@code [local]} / {@code LOCAL_FIRST}={@code [local, redis]} / {@code DISTRIBUTED}={@code [redis]}。</li>
 *   <li><b>轴二 · ProjectionDispatchPhase</b>（本枚举）--本地投影何时执行：{@link #IN_TRANSACTION}（命令事务内、提交前）/
 *       {@link #AFTER_COMMIT}（提交后）。仅本地腿适用。</li>
 * </ul>
 *
 * <p><b>不定义 ProjectionConsistency</b>（ADR-0006 §2.8 红线 2）：一致性由 delivery 通道 + 本派发时序 + Store 事务契约
 * 共同形成，<b>不自造一致性 enum/开关</b>。{@code local.durable}（ADR-0002 §2.3）是本地腿是否经 Outbox 的可靠性配置，
 * <b>非</b> per-projection opt-in，与本枚举正交。</p>
 *
 * <p>一致性取值（ADR-0006 §2.6 表）：</p>
 * <ul>
 *   <li>同事务强一致 = {@code LOCAL} + {@link #IN_TRANSACTION}</li>
 *   <li>本地最终一致 = {@code LOCAL} + {@link #AFTER_COMMIT}（即现状 {@code @ProjectionProcess} 语义，C2 向后兼容零行为变更）</li>
 *   <li>{@code DISTRIBUTED} 不触发本地事务投影（C2 gate 3）</li>
 *   <li>{@code LOCAL_FIRST} 本地腿按本枚举绑定执行一次，Redis 腿由 C3a 异步</li>
 * </ul>
 *
 * @see LocalProjectionRegistrar
 * @since 2.1-C2
 */
public enum ProjectionDispatchPhase {

    /**
     * 命令事务内派发（提交前）--同事务强一致：投影写与写模型同事务，投影失败回滚写模型。
     *
     * <p>由 C2 {@code InTransactionProjectionDispatcher} 在 {@code DefaultDomainEventCollector.beforeCommit}
     * 内（{@code persistAndPublish} 之后）直接派发，跑在命令事务内（<b>非</b>新 {@code @TransactionalEventListener(BEFORE_COMMIT)}
     * --Spring 6.1.15 进入 beforeCommit 时同步器快照已取，新注册的 BEFORE_COMMIT listener 会漏本轮回调）。异常原样抛
     * -&gt; 命令事务回滚（写模型 + 读模型 + Outbox 一并回滚）。</p>
     */
    IN_TRANSACTION,

    /**
     * 提交后派发（AFTER_COMMIT）--本地最终一致：写模型提交后派发投影，投影失败不影响写模型，读模型有瞬时滞后。
     *
     * <p>即现状 {@code @ProjectionProcess} 投影的实际语义（经 {@code EventPublisherListener}
     * {@code @TransactionalEventListener} + {@code REQUIRES_NEW} 提交后新事务执行）。C2 默认绑定，向后兼容零行为变更。</p>
     */
    AFTER_COMMIT
}
