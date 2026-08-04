package com.orion.api.event;

import java.time.Instant;

/**
 * 唯一运行时领域事件契约——纯业务接口，零基础设施依赖。
 *
 * <p>具体实现可以使用 {@code orion-core} 中的抽象类
 * {@code com.orion.core.event.DomainEvent}，但事件边界只依赖本接口。事件身份和发生时间
 * 属于领域事件本身；聚合根身份和版本是可选的领域元数据。</p>
 *
 * <p><b>P2-3</b>：默认进程内派发链（{@code InMemoryEventBus} → {@code EventHandlerInvoker}）
 * 已切到 {@code orion-event-core} 的 {@code DomainEventHandler} 边界，支持纯
 * {@code api.event.DomainEvent} 实现；{@code orion-core} 中的抽象类仍作为带 ID 生成和聚合根绑定能力的
 * 兼容基类保留。</p>
 */
public interface DomainEvent {

    /** 事件唯一标识。 */
    String getId();

    /** 事件发生时间。 */
    Instant getRaisedAt();

    /** 事件对应的聚合根 ID */
    default String getArId() {
        return null;
    }

    /** 聚合版本号（用于幂等与顺序判定） */
    default Long getVersion() {
        return null;
    }
}
