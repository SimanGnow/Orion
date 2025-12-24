package com.orion.core.event.data;

import com.orion.core.event.Event;

import java.time.Instant;

public interface EventData<T extends Event> {
    String getEventId();

    T getPayload();

    Instant getTimestamp();
}
