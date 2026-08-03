package com.orion.event.core.domain;

import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventData;

/** Dispatches a persisted local delivery through the in-process handler chain. */
@FunctionalInterface
public interface EventDispatcher {

    void dispatch(EventProcessingMode mode, DomainEventData<?> event);
}
