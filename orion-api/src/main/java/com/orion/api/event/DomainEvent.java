package com.orion.api.event;

/**
 * 领域事件契约——纯业务接口，零基础设施依赖。
 *
 * <p>具体实现为 {@code orion-core} 中的抽象类 {@code com.orion.core.event.DomainEvent}
 * （携带 ID 生成、聚合根绑定等基础设施能力）。本接口仅暴露事件数据包装
 * （{@link com.orion.api.event.data.DomainEventData}）所需的契约面，使总线端口
 * 可定义在 {@code orion-event-core} 而不回依赖 {@code orion-core}。</p>
 */
public interface DomainEvent extends Event {

    /** 事件对应的聚合根 ID */
    String getArId();

    /** 聚合版本号（用于幂等与顺序判定） */
    Long getVersion();
}
