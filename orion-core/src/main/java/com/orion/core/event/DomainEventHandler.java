package com.orion.core.event;

public interface DomainEventHandler <E extends DomainEvent> {

    void handle(E domainEvent);
}
