package com.orion.outbox.jpa.writer;

import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.port.OutboxDeliveryWriter;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.HashSet;
import java.util.List;

/**
 * JPA Outbox 投递快照写入能力；U3 不注册生产 bean，由 U2 接线。
 */
public final class JpaOutboxDeliveryWriter implements OutboxDeliveryWriter {

    private final OutboxEventRepository repository;

    public JpaOutboxDeliveryWriter(OutboxEventRepository repository) {
        this.repository = repository;
    }

    @Override
    public void appendAll(List<OutboxDelivery> deliveries) {
        if (deliveries == null || deliveries.isEmpty()) {
            return;
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "Outbox deliveries must be appended inside the caller transaction");
        }
        deliveries.forEach(JpaOutboxDeliveryWriter::validate);
        ensureDistinctDeliveryKeys(deliveries);
        repository.saveAll(deliveries.stream().map(OutboxEvent::new).toList());
    }

    private static void ensureDistinctDeliveryKeys(List<OutboxDelivery> deliveries) {
        var keys = new HashSet<OutboxDeliveryKey>();
        for (OutboxDelivery delivery : deliveries) {
            OutboxDeliveryKey key = OutboxDeliveryKey.from(delivery);
            if (!keys.add(key)) {
                throw new IllegalArgumentException("duplicate delivery key in delivery batch: " + key);
            }
        }
    }

    private static void validate(OutboxDelivery delivery) {
        if (delivery == null) {
            throw new IllegalArgumentException("delivery must not be null");
        }
        var eventData = delivery.eventData();
        if (eventData == null) {
            throw new IllegalArgumentException("delivery.eventData must not be null");
        }
        var payload = eventData.getPayload();
        if (payload == null) {
            throw new IllegalArgumentException("delivery.eventData.payload must not be null");
        }
        if (isBlank(eventData.getEventId())) {
            throw new IllegalArgumentException("delivery.eventData.eventId must not be blank");
        }
        if (!eventData.getEventId().equals(payload.getId())) {
            throw new IllegalArgumentException("delivery eventId must equal payload.getId()");
        }
        if (eventData.getTimestamp() == null) {
            throw new IllegalArgumentException("delivery.eventData.timestamp must not be null");
        }
        if (delivery.channel() == null) {
            throw new IllegalArgumentException("delivery.channel must not be null");
        }
        if (isBlank(delivery.partitionKey())) {
            throw new IllegalArgumentException("delivery.partitionKey must not be blank");
        }
        if (isBlank(delivery.eventType())) {
            throw new IllegalArgumentException("delivery.eventType must not be blank");
        }
        if (delivery.schemaVersion() <= 0) {
            throw new IllegalArgumentException("delivery.schemaVersion must be positive");
        }
        if (delivery.channel() == Channel.DISTRIBUTED
                && (isBlank(delivery.transportTarget()) || isBlank(delivery.topic()))) {
            throw new IllegalArgumentException(
                    "distributed delivery transportTarget and topic must not be blank");
        }
        if (delivery.channel() == Channel.LOCAL
                && (delivery.transportTarget() != null || delivery.topic() != null)) {
            throw new IllegalArgumentException(
                    "local delivery transportTarget and topic must be null");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
