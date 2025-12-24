package com.orion.core.event;

public interface DomainEventToIntegrationEventConverter<D extends DomainEvent, I extends IntegrationEvent> {
    /**
     * 转换领域事件为集成事件
     */
    I convert(D domainEvent);
}