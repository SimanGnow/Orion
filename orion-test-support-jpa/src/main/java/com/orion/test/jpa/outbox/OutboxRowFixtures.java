package com.orion.test.jpa.outbox;

import com.orion.core.outbox.OutboxEventEntity;
import com.orion.outbox.jpa.entity.OutboxEvent;

/**
 * 测试用 {@link OutboxEvent} 行构造工厂：跳过业务路径，直接构造给定状态的 outbox 行。
 */
public final class OutboxRowFixtures {

    private static final String DEFAULT_EVENT_CLASS = "com.orion.test.FakeEvent";
    private static final String DEFAULT_EVENT_DATA = "{}";

    private OutboxRowFixtures() {
    }

    public static OutboxEvent initRow(String eventId) {
        return rowInState(eventId, OutboxEventEntity.EventState.INIT);
    }

    public static OutboxEvent processingRow(String eventId) {
        return rowInState(eventId, OutboxEventEntity.EventState.PROCESSING);
    }

    /**
     * @deprecated P0-3 起改名为 {@link #processingRow(String)}，对齐 PREPARED→PROCESSING 状态枚举重命名。
     */
    @Deprecated(forRemoval = true)
    public static OutboxEvent preparedRow(String eventId) {
        return processingRow(eventId);
    }

    public static OutboxEvent succeedRow(String eventId) {
        return rowInState(eventId, OutboxEventEntity.EventState.SUCCEED);
    }

    public static OutboxEvent failedRow(String eventId, String errorMessage) {
        OutboxEvent row = rowInState(eventId, OutboxEventEntity.EventState.FAILED);
        row.setErrorMessage(errorMessage);
        return row;
    }

    public static OutboxEvent rowInState(String eventId, OutboxEventEntity.EventState state) {
        OutboxEvent row = new OutboxEvent();
        row.setEventId(eventId);
        row.setEventClass(DEFAULT_EVENT_CLASS);
        row.setEventData(DEFAULT_EVENT_DATA);
        row.setEventType(OutboxEventEntity.EventType.INTEGRATION);
        row.setState(state);
        row.setRetryCount(0);
        row.setMaxRetries(3);
        return row;
    }
}
