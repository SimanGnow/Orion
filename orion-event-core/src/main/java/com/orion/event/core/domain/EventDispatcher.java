package com.orion.event.core.domain;

import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventEnvelope;

/** 通过进程内 handler 链派发一条持久化的本地投递。 */
@FunctionalInterface
public interface EventDispatcher {

    void dispatch(EventProcessingMode mode, DomainEventEnvelope<?> event);
}
