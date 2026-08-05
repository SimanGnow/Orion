package com.orion.outbox.jpa.factory;

import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.core.outbox.OutboxEventEntity;
import com.orion.core.outbox.OutboxEventFactory;
import com.orion.outbox.jpa.entity.OutboxEvent;
import org.springframework.stereotype.Component;

/**
 * JPA实现的OutboxEvent工厂
 */
public class JpaOutboxEventFactory implements OutboxEventFactory {

    @Override
    public OutboxEventEntity createOutboxEvent(DomainEventEnvelope<?> eventData) {
        return new OutboxEvent(eventData);
    }
}
