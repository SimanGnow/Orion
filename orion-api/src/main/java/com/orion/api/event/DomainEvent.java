package com.orion.api.event;

/**
 * 领域事件契约——纯业务接口，零基础设施依赖。
 *
 * <p>具体实现为 {@code orion-core} 中的抽象类 {@code com.orion.core.event.DomainEvent}
 * （携带 ID 生成、聚合根绑定等基础设施能力）。本接口仅暴露事件数据包装
 * （{@link com.orion.api.event.data.DomainEventData}）所需的契约面，使总线端口
 * 可定义在 {@code orion-event-core} 而不回依赖 {@code orion-core}。</p>
 *
 * <p><b>2.0 范围限制（P1-4）</b>：本接口当前**仅作为打破循环依赖的上界类型**。
 * 默认进程内派发链（{@code InMemoryEventBus} → {@code EventHandlerInvoker}）仍把 payload
 * 下转型回 {@code com.orion.core.event.DomainEvent} 抽象类以匹配 {@code DomainEventHandler} 的边界——
 * 因此**纯 {@code api.event.DomainEvent} 实现（不继承 orion-core 抽象类）虽可通过编译，
 * 但会在默认总线上抛 {@code ClassCastException}**。完整「纯 api 事件」扩展面留待后续/P2。</p>
 */
public interface DomainEvent extends Event {

    /** 事件对应的聚合根 ID */
    String getArId();

    /** 聚合版本号（用于幂等与顺序判定） */
    Long getVersion();
}
