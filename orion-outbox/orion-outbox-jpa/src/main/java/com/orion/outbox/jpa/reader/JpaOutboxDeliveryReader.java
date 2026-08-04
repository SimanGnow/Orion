package com.orion.outbox.jpa.reader;

import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.service.OutboxEventMapper;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;

import java.util.Objects;

/**
 * 基于 JPA 的快照读取器。根据持久化复合键重新加载一条不可变投递记录。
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
