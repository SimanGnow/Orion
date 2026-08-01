package com.orion.event.core.receive;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.EventData;

/**
 * Persists per-consumer receipts for received domain events.
 */
public interface ReceivedEventRepository {

    void save(EventData<? extends DomainEvent> eventData, String consumerId);

    boolean exists(String consumerId, String eventId);
}
