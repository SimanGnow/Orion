package com.orion.infrastructure.event;

import com.orion.core.event.EventProcessingMode;
import com.orion.core.event.bus.EventBus;
import com.orion.core.event.data.DomainEventData;
import com.orion.core.event.data.IntegrationEventData;
import com.orion.infrastructure.event.domain.DomainEventTransactionCommittedEvent;
import com.orion.infrastructure.event.integration.IntegrationEventTransactionCommittedEvent;
import com.orion.infrastructure.event.service.OutboxEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.function.Consumer;


@RequiredArgsConstructor
@Component
public class EventPublisherListener {
    private final EventBus eventBus;
    private final OutboxEventService outboxEventService;

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handle(IntegrationEventTransactionCommittedEvent event) {
        processEvents(event.getEvents(), eventData -> eventBus.integration().publish(eventData));
    }

    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handle(DomainEventTransactionCommittedEvent event) {
        processEvents(event.getEvents(), eventData -> eventBus.domain().publish(EventProcessingMode.SYNC, eventData));
    }

    private <T> void processEvents(List<T> events, Consumer<T> publisher) {
        for (T eventData : events) {
            String eventId = extractEventId(eventData);
            try {
                outboxEventService.markAsPreparedByEventId(eventId);

                publisher.accept(eventData);

                outboxEventService.markSucceedByEventId(eventId);
            } catch (Exception e) {
                outboxEventService.markFailedByEventId(eventId, e.getMessage());
            }
        }
    }

    /**
     * 提取事件 ID
     */
    private <T> String extractEventId(T eventData) {
        if (eventData instanceof IntegrationEventData<?> integrationEvent) {
            return integrationEvent.getEventId();
        } else if (eventData instanceof DomainEventData<?> domainEvent) {
            return domainEvent.getEventId();
        }
        throw new IllegalArgumentException("Unsupported event type: " + eventData.getClass());
    }
}