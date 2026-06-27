package com.orion.api.event;

/**
 * 集成事件契约——纯业务接口，零基础设施依赖。
 *
 * <p>P3-1a-2（ADR-0004 §2.1/§2.2）：{@code IntegrationEvent} 从 {@link Event} 的 sibling
 * 收敛为 {@link DomainEvent} 的子接口（api 接口层级合并）。合并后集成事件 IS-A DomainEvent，
 * 为阶段三「单一 {@code EventBus.publish(E)} 入口」铺路；<b>只合 api 接口层级、不合 core 抽象基类</b>
 * （{@code core.event.integration.IntegrationEvent} 仍非 {@code core.event.DomainEvent} 子类）。
 *
 * <p><b>编译破坏缓解</b>：外部直接实现 {@code api.IntegrationEvent} 且未实现 {@code getArId()/getVersion()}
 * 的代码，合并后因继承新抽象父接口会编译失败——本接口提供 {@code default ...{return null;}} 兜底，
 * 外部代码无需改动即可编译。语义：{@code null} = 非聚合派生的集成事件（{@link #getArId()} / {@link #getVersion()}
 * 仅聚合事件有意义）。
 *
 * <p>具体实现为 {@code orion-core} 中的抽象类
 * {@code com.orion.core.event.integration.IntegrationEvent}（携带 topic 推断等能力）。
 * 本接口暴露集成事件数据包装（{@link com.orion.api.event.data.IntegrationEventData}）
 * 所需的契约面。</p>
 *
 * @see DomainEvent
 */
public interface IntegrationEvent extends DomainEvent {

    /** 主题/队列名称 */
    String getTopic();

    /**
     * 非聚合派生的集成事件返回 {@code null}（语义：null = 非聚合集成事件）。
     *
     * <p>聚合派生的集成事件（若未来出现）可覆写此方法返回聚合 ID。
     * {@code OutboxEvent.streamId} 派生口径（P2-6）——{@code arId==null} 时回退 {@code event_id}，
     * 不引入 null 污染。</p>
     */
    @Override
    default String getArId() {
        return null;
    }

    /**
     * 非聚合派生的集成事件返回 {@code null}（语义：null = 非聚合集成事件，无聚合版本）。
     */
    @Override
    default Long getVersion() {
        return null;
    }
}
