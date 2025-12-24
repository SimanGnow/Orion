package com.orion.core.event.data;

import com.orion.core.event.IntegrationEvent;

public interface IntegrationEventData<T extends IntegrationEvent> extends EventData<T> {
    String getTopic();

    Class<T> getType();
}
