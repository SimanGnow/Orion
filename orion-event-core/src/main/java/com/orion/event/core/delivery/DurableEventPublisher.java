package com.orion.event.core.delivery;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;

import java.util.List;

/**
 * 在事务边界内创建持久化 Outbox 投递快照的入口。
 */
public interface DurableEventPublisher {

    /** 在调用方的活动事务中发布一个事件。 */
    default void publish(Object source, DomainEventEnvelope<? extends DomainEvent> event) {
        publishAll(source, List.of(event));
    }

    /**
     * 在调用方的活动事务中规划、校验并持久化完整事件批次。
     */
    void publishAll(Object source, List<? extends DomainEventEnvelope<? extends DomainEvent>> events);
}
