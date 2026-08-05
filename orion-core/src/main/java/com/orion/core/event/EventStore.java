package com.orion.core.event;

import com.orion.api.event.data.DomainEventEnvelope;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * 领域事件的核心存储组件，负责事件的持久化和检索
 */
public interface EventStore {
    default void append(DomainEventEnvelope<?>... events) {
        append(Arrays.asList(events));
    }

    void append(List<DomainEventEnvelope<?>> events);

    List<DomainEventEnvelope<?>> load(String aggregateIdentifier, int limit);

    default List<DomainEventEnvelope<?>> load(String aggregateIdentifier) {
        return load(aggregateIdentifier, Integer.MAX_VALUE);
    }

    List<DomainEventEnvelope<?>> load(
            String aggregateIdentifier,
            Instant headEventTime,
            Instant tailEventTime);

    boolean exists(String aggregateIdentifier);
}
