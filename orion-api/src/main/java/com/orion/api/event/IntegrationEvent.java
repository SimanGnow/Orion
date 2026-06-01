package com.orion.api.event;

/**
 * 集成事件契约——纯业务接口，零基础设施依赖。
 *
 * <p>具体实现为 {@code orion-core} 中的抽象类
 * {@code com.orion.core.event.integration.IntegrationEvent}（携带 topic 推断等能力）。
 * 本接口暴露集成事件数据包装（{@link com.orion.api.event.data.IntegrationEventData}）
 * 所需的契约面。</p>
 */
public interface IntegrationEvent extends Event {

    /** 主题/队列名称 */
    String getTopic();
}
