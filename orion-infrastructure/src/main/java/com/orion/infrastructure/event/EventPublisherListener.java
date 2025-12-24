package com.orion.infrastructure.event;

import com.orion.core.event.EventProcessingMode;
import com.orion.core.event.bus.EventBus;
import com.orion.core.event.data.DomainEventData;
import com.orion.infrastructure.event.domain.DomainEventTransactionCommittedEvent;
import com.orion.infrastructure.event.integration.IntegrationEventTransactionCommittedEvent;
import com.orion.infrastructure.event.service.OutboxEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;


@RequiredArgsConstructor
@Component
public class EventPublisherListener {
    private final EventBus eventBus;
    private final OutboxEventService outboxEventService;

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handle(IntegrationEventTransactionCommittedEvent event) {
        eventBus.integration().publish(event.getEvents());
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handle(DomainEventTransactionCommittedEvent event) {
        for (DomainEventData<?> eventData : event.getEvents()) {
            try {
                outboxEventService.markAsPreparedByEventId(eventData.getEventId());
                eventBus.domain().publish(EventProcessingMode.SYNC, List.of(eventData));
                outboxEventService.markSucceedByEventId(eventData.getEventId());
            } catch (Exception e) {
                outboxEventService.markFailedByEventId(eventData.getEventId(), e.getMessage());
            }
        }
    }
}