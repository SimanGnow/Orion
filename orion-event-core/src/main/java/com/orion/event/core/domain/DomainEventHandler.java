package com.orion.event.core.domain;

import com.orion.api.event.DomainEvent;

/**
 * 领域事件处理器契约。
 *
 * @param <E> 领域事件类型
 */
public interface DomainEventHandler<E extends DomainEvent> {

    void handle(E domainEvent);
}
