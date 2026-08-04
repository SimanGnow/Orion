package com.orion.test.jpa.outbox;

import com.orion.core.outbox.OutboxEventEntity;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.jpa.entity.OutboxEvent;

/**
 * 测试用 {@link OutboxEvent} 行构造工厂：跳过业务路径，直接构造给定状态的 outbox 行。
 */
public final class OutboxRowFixtures {

    private static final String DEFAULT_EVENT_CLASS = "com.orion.test.FakeEvent";
    private static final String DEFAULT_EVENT_DATA = "{}";

    private OutboxRowFixtures() {
    }

    public static OutboxEvent initRow(OutboxDeliveryKey key) {
        return rowInState(key, OutboxEventEntity.EventState.INIT);
    }

    public static OutboxEvent processingRow(OutboxDeliveryKey key) {
        return rowInState(key, OutboxEventEntity.EventState.PROCESSING);
    }

    public static OutboxEvent succeedRow(OutboxDeliveryKey key) {
        return rowInState(key, OutboxEventEntity.EventState.SUCCEED);
    }

    public static OutboxEvent failedRow(OutboxDeliveryKey key, String errorMessage) {
        OutboxEvent row = rowInState(key, OutboxEventEntity.EventState.FAILED);
        row.setErrorMessage(errorMessage);
        return row;
    }

    public static OutboxEvent rowInState(OutboxDeliveryKey key, OutboxEventEntity.EventState state) {
        OutboxEvent row = new OutboxEvent();
        row.setEventId(key.eventId());
        row.setEventClass(DEFAULT_EVENT_CLASS);
        row.setEventData(DEFAULT_EVENT_DATA);
        row.setEventKind(key.channel() == Channel.DISTRIBUTED
                ? OutboxEventEntity.EventType.INTEGRATION
                : OutboxEventEntity.EventType.DOMAIN);
        row.setChannel(key.channel());
        row.setState(state);
        row.setRetryCount(0);
        row.setMaxRetries(3);
        return row;
    }
}
