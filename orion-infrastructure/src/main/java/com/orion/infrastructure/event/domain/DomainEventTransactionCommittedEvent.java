package com.orion.infrastructure.event.domain;

import com.orion.infrastructure.event.data.GenericDomainEventData;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

import java.util.List;

@Getter
public class DomainEventTransactionCommittedEvent extends ApplicationEvent {
    private final List<GenericDomainEventData<?>> events;

    public DomainEventTransactionCommittedEvent(Object source, List<GenericDomainEventData<?>> events) {
        super(source);
        this.events = events;
    }
}