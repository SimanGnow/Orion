package com.orion.event.core.receive;

import com.orion.api.event.DomainEvent;

/**
 * 感知 broker 封装的 handler 端口。
 */
@FunctionalInterface
public interface ReceivedEventHandler<E extends DomainEvent> {

    void handle(ReceivedEventEnvelope<E> envelope);
}
