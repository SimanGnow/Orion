package com.orion.infrastructure.event.integration;

import com.orion.infrastructure.event.data.GenericIntegrationEventData;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

import java.util.List;

@Getter

public class IntegrationEventTransactionCommittedEvent extends ApplicationEvent {
    private final List<GenericIntegrationEventData<?>> events;

    public IntegrationEventTransactionCommittedEvent(Object source, List<GenericIntegrationEventData<?>> events) {
        super(source);
        this.events = events;
    }
}