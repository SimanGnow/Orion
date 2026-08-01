package com.orion.outbox.jpa.reader;

import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.service.OutboxEventMapper;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;

import java.util.Objects;

/**
 * JPA-backed snapshot reader. It reloads one immutable delivery row by its durable composite key.
 */
public final class JpaOutboxDeliveryReader implements OutboxDeliveryReader {

    private final OutboxEventRepository repository;
    private final OutboxEventMapper eventMapper;

    public JpaOutboxDeliveryReader(OutboxEventRepository repository, OutboxEventMapper eventMapper) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.eventMapper = Objects.requireNonNull(eventMapper, "eventMapper must not be null");
    }

    @Override
    public OutboxDelivery require(OutboxDeliveryKey key) {
        Objects.requireNonNull(key, "key must not be null");
        OutboxEvent row = repository.findByEventIdAndChannel(key.eventId(), key.channel());
        if (row == null) {
            throw new IllegalStateException("Outbox delivery snapshot not found for key: " + key);
        }
        if (!key.eventId().equals(row.getEventId()) || key.channel() != row.getChannel()) {
            throw new IllegalStateException("Outbox delivery snapshot key mismatch: " + key);
        }
        return eventMapper.mapToDelivery(row);
    }
}
