package com.orion.api.event;

/**
 * 领域事件契约——纯业务接口，零基础设施依赖。
 *
 * <p>具体实现为 {@code orion-core} 中的抽象类 {@code com.orion.core.event.DomainEvent}
 * （携带 ID 生成、聚合根绑定等基础设施能力）。本接口仅暴露事件数据包装
 * （{@link com.orion.api.event.data.DomainEventData}）所需的契约面，使总线端口
 * 可定义在 {@code orion-event-core} 而不回依赖 {@code orion-core}。</p>
 *
 * <p><b>P2-3</b>：默认进程内派发链（{@code InMemoryEventBus} → {@code EventHandlerInvoker}）
 * 已切到 {@code orion-event-core} 的 {@code DomainEventHandler} 边界，支持纯
 * {@code api.event.DomainEvent} 实现；{@code orion-core} 中的抽象类仍作为带 ID 生成和聚合根绑定能力的
 * 兼容基类保留。</p>
 */
public interface DomainEvent extends Event {

    /** 事件对应的聚合根 ID */
    default String getArId() {
        return null;
    }

    /** 聚合版本号（用于幂等与顺序判定） */
    default Long getVersion() {
        return null;
    }
}
