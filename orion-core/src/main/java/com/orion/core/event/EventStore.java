package com.orion.core.event;

import com.orion.core.event.data.DomainEventData;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * 领域事件的核心存储组件，负责事件的持久化和检索
 */
public interface EventStore {
    default void append(DomainEventData<?>... events) {
        append(Arrays.asList(events));
    }

    void append(List<DomainEventData<?>> events);

    List<DomainEventData<?>> load(String aggregateIdentifier, int limit);

    default List<DomainEventData<?>> load(String aggregateIdentifier) {
        return load(aggregateIdentifier, Integer.MAX_VALUE);
    }

    List<DomainEventData<?>> load(
            String aggregateIdentifier,
            Instant headEventTime,
            Instant tailEventTime);

    boolean exists(String aggregateIdentifier);
}