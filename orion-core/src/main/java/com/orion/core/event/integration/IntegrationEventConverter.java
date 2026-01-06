package com.orion.core.event.integration;

import com.orion.core.event.DomainEvent;

public interface IntegrationEventConverter<D extends DomainEvent, I extends IntegrationEvent> {
    /**
     * 转换领域事件为集成事件
     */
    I convert(D domainEvent);
}