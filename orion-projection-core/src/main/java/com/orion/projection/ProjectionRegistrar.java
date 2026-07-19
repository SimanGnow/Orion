package com.orion.projection;

import com.orion.api.event.Event;

/**
 * 中性订阅缝 SPI--「事件类型 -&gt; 投影处理」的通道无关注册入口。
 *
 * <p>ADR-0006 裁决二/三定义的中性订阅缝（{@code orion-projection-core} 内）。投影器经本接口注册，
 * 绑定层（C2 同步 / C3a 异步）在各通道读取注册表并路由到对应 invoker：</p>
 * <ul>
 *   <li><b>同步通道</b>（C2）：绑定层把注册的 {@link Projection} 路由到 {@code EventHandlerInvoker}
 *       （今日双总线下进程内领域派发；{@code @ProjectionProcess} 适配器经此缝接入，向后兼容，
 *       ADR-0006 §2.4）。</li>
 *   <li><b>异步通道</b>（C3a）：绑定层把注册的 {@link Projection} 经 {@code IntegrationEventConsumer}
 *       接入（{@code IntegrationEventHandlerInvoker} 承载幂等，P2-7）。</li>
 * </ul>
 *
 * <p>单总线（ADR-0002 路径 B，P3-3）落地后，订阅归一，<b>只换绑定层</b>，{@link Projection} 实现与本
 * 注册缝不动（ADR-0006 §2.3 推论）。</p>
 *
 * <p><b>前向兼容红线（ADR-0006 §2.8 红线 1）</b>：本接口<b>不引用</b>
 * {@code DomainEventBus} / {@code IntegrationEventBus} / {@code EventHandlerInvoker} /
 * {@code IntegrationEventHandlerInvoker}--绑定层在各通道提供，SPI 不感知具体 invoker。ArchUnit 守卫
 * （{@code projectionSpiDoesNotReferenceDualBusTypes}）钉死此红线。</p>
 *
 * @see Projection
 */
public interface ProjectionRegistrar {

    /**
     * 注册一个投影：事件类型 {@code eventType} -&gt; {@link Projection}。
     *
     * <p>绑定层（C2/C3a）在各通道提供实现，{@code register} 内部路由到对应 invoker（同步 -> EventHandlerInvoker /
     * 异步 -> IntegrationEventConsumer）；本接口不暴露 invoker，保持通道无关。</p>
     *
     * @param eventType  投影处理的事件类型（{@link com.orion.api.event.DomainEvent} /
 *                    {@link com.orion.api.event.IntegrationEvent} 子类型）
     * @param projection 投影处理单元
     * @param <E>        事件类型上界
     */
    <E extends Event> void register(Class<E> eventType, Projection<E> projection);
}
