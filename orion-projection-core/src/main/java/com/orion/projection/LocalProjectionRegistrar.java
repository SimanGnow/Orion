package com.orion.projection;

import com.orion.api.event.Event;

/**
 * 本地（同步）通道投影注册器 SPI--{@link ProjectionRegistrar} 的本地子接口，增 {@link ProjectionDispatchPhase} 参数。
 *
 * <p>C2 新增（ADR-0006 §2.6 轴二）。中性 {@link ProjectionRegistrar}（C1）保持通道无关、<b>不被本地事务概念污染</b>
 * （C2 design baseline）；本子接口承载本地投影的派发时序绑定。C3a 的 broker 注册器只实现中性
 * {@link ProjectionRegistrar}，<b>无需理解</b> {@link ProjectionDispatchPhase#IN_TRANSACTION}。</p>
 *
 * <p><b>opt-in = 注册时显式绑定策略，非 Projection 类属性</b>（C2 design baseline）：同一 {@link Projection} 实现可在
 * 不同应用装配中按 {@link ProjectionDispatchPhase#AFTER_COMMIT} 或 {@link ProjectionDispatchPhase#IN_TRANSACTION} 注册
 * --事务语义是订阅/绑定策略，不是投影类固有属性。默认 {@link #register(Class, Projection)} =
 * {@link ProjectionDispatchPhase#AFTER_COMMIT}（声明式 {@code @ProjectionProcess} 自动扫描走此默认，零行为变更）；
 * 同事务经 {@link #register(Class, Projection, ProjectionDispatchPhase)} 显式 opt-in（编程式，类型安全，不用
 * stringly-typed 配置属性）。</p>
 *
 * @see ProjectionRegistrar
 * @see ProjectionDispatchPhase
 * @since 2.1-C2
 */
public interface LocalProjectionRegistrar extends ProjectionRegistrar {

    /**
     * 注册投影并显式指定本地派发时序。
     *
     * <p>绑定层（C2，orion-spring）按 phase 路由：{@link ProjectionDispatchPhase#AFTER_COMMIT} -&gt; 既有
     * {@code EventHandlerInvoker} AFTER_COMMIT 路径；{@link ProjectionDispatchPhase#IN_TRANSACTION} -&gt;
     * {@code InTransactionProjectionDispatcher} 独立注册表（命令事务内派发）。</p>
     *
     * @param eventType  投影处理的事件类型（{@link com.orion.api.event.DomainEvent} / {@link com.orion.api.event.IntegrationEvent} 子类型）
     * @param projection 投影处理单元
     * @param phase      本地派发时序
     * @param <E>        事件类型上界
     */
    <E extends Event> void register(Class<E> eventType, Projection<E> projection, ProjectionDispatchPhase phase);

    /**
     * 默认注册（{@link ProjectionDispatchPhase#AFTER_COMMIT}）--便利方法，等价
     * {@code register(eventType, projection, AFTER_COMMIT)}。
     *
     * <p>{@code @ProjectionProcess} 自动扫描经此默认绑定（C2 向后兼容零行为变更）。</p>
     */
    @Override
    default <E extends Event> void register(Class<E> eventType, Projection<E> projection) {
        register(eventType, projection, ProjectionDispatchPhase.AFTER_COMMIT);
    }
}
