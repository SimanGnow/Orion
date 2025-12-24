package com.orion.core.event.data;

import com.orion.core.event.DomainEvent;

public interface DomainEventData<T extends DomainEvent> extends EventData<T> {
    String getArId();
}
