package com.orion.it.outbox;

import com.orion.core.event.integration.IntegrationEvent;

/**
 * 测试用 IntegrationEvent，用于在 IT 中通过 {@code JpaOutboxEventMapper.mapToEventData}
 * 反序列化 outbox row 的 event_data JSON。
 * <p>
 * 必须是 {@code public} 类（Gson 反射需要可访问），且有 protected 无参构造（由 IntegrationEvent 继承）。
 */
public class TestRecoveredIntegrationEvent extends IntegrationEvent {

    public TestRecoveredIntegrationEvent() {
        super();
    }
}
