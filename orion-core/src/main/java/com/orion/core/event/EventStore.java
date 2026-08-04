package com.orion.core.event;

import com.orion.api.event.data.EventData;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * 领域事件的核心存储组件，负责事件的持久化和检索
 */
public interface EventStore {
    default void append(EventData<?>... events) {
        append(Arrays.asList(events));
    }

    void append(List<EventData<?>> events);

    List<EventData<?>> load(String aggregateIdentifier, int limit);

    default List<EventData<?>> load(String aggregateIdentifier) {
        return load(aggregateIdentifier, Integer.MAX_VALUE);
    }

    List<EventData<?>> load(
            String aggregateIdentifier,
            Instant headEventTime,
            Instant tailEventTime);

    boolean exists(String aggregateIdentifier);
}
