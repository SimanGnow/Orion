package com.orion.projection;

import com.orion.api.event.Event;

/**
 * 投影处理单元 SPI--声明「某类事件 -&gt; 读模型变更」的处理单元（通道无关）。
 *
 * <p>ADR-0006（Accepted）裁决二定义的四个新增 SPI 之一，落 {@code orion-projection-core}
 * （package {@code com.orion.projection}）。投影器只负责「消费事件、产出读模型变更」，不感知事件
 * 来自进程内派发（同步通道）还是 broker 消费（异步通道）--投递差异由 delivery 语义（ADR-0006 §2.6）
 * 表达，绑定层在各通道提供（C2 同步 / C3a 异步）。</p>
 *
 * <p><b>前向兼容红线（ADR-0006 §2.8 红线 1）</b>：本接口通道无关，<b>不引用</b>
 * {@code DomainEventBus} / {@code IntegrationEventBus} / {@code EventHandlerInvoker} /
 * {@code IntegrationEventHandlerInvoker}--这四个类型会被 ADR-0002 路径 B（P3-3 单总线）删除或归一，
 * 引用即反向耦合。订阅缝锚到 {@link ProjectionRegistrar} 的中性注册入口，绑定层路由到各通道 invoker。
 * ArchUnit 守卫（{@code projectionSpiDoesNotReferenceDualBusTypes}）钉死此红线。</p>
 *
 * <p><b>两个如实记录的风险（ADR-0006 §2.8）</b>：</p>
 * <ul>
 *   <li><b>反向耦合</b>--本锚点引用 ADR-0002 路径 B 的 delivery/channel 元数据模型（仍 Proposed），
 *       其评审改动则本接口措辞须跟修（已接受的前向耦合成本）。</li>
 *   <li><b>投递轴不消失</b>--单总线消除类型分裂与顶层总线接口分裂，<b>非</b>投递轴；双通道区分在单总线后
 *       从「按类型/按总线」变为「按 delivery 元数据」而非合一。</li>
 * </ul>
 *
 * @param <E> 处理的事件类型（{@link com.orion.api.event.DomainEvent} / {@link com.orion.api.event.IntegrationEvent} 子类型）
 * @see ProjectionStore
 * @see ProjectionCheckpoint
 * @see ProjectionRegistrar
 */
public interface Projection<E extends Event> {

    /**
     * 处理单个事件，产出读模型变更（经 {@link ProjectionStore} 持久化或使用方自有仓储）。
     *
     * <p>语义对齐既有 {@code @ProjectionProcess#on(DomainEvent)}（C2 重构为 {@code Projection} 适配器，
     * 向后兼容 {@code on(Event)} 零改动，ADR-0006 §2.4）。</p>
     *
     * @param event 事件（通道无关）
     */
    void on(E event);

    /**
     * 投影名--用于 {@link ProjectionCheckpoint} 分片键 {@code projection_name}、日志、可观测。
     * 默认实现类简名；多实例投影可覆写以区分。
     *
     * @return 投影名（非 null）
     */
    default String projectionName() {
        return getClass().getSimpleName();
    }
}
