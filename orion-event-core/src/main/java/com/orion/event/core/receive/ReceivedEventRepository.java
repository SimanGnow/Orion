package com.orion.event.core.receive;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.EventData;

/**
 * 持久化各消费者收到领域事件后的 receipt。
 */
public interface ReceivedEventRepository {

    void save(EventData<? extends DomainEvent> eventData, String consumerId);

    boolean exists(String consumerId, String eventId);
}
