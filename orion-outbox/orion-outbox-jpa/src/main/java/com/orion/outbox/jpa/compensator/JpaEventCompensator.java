package com.orion.outbox.jpa.compensator;

import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.compensator.CompensationExecutor;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.core.service.OutboxFindNextRetry;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.service.OutboxCursor;

import java.util.List;

/**
 * JPA 实现的事件补偿器
 * <p>
 * 继承 CompensationExecutor，实现存储特定的查询和游标提取逻辑
 * </p>
 */
public class JpaEventCompensator extends CompensationExecutor {

    public JpaEventCompensator(OutboxFindNextRetry findNextRetry,
                               OutboxEventService eventService,
                               OutboxDeliveryReader deliveryReader,
                               OutboxChannelPublisher channelPublisher,
                               WorkerIdGenerator workerIdGenerator,
                               long leaseMs) {
        super(findNextRetry, eventService, deliveryReader, channelPublisher, workerIdGenerator, leaseMs);
    }

    @Override
    protected List<?> findNextRetryBatch(Object cursor, int batchSize, int lookBackSeconds, java.time.Instant leaseExpiredBefore) {
        return findNextRetry.findNextRetry(cursor, batchSize, lookBackSeconds, leaseExpiredBefore);
    }

    @Override
    protected OutboxDeliveryKey extractDeliveryKey(Object event) {
        if (!(event instanceof OutboxEvent outboxEvent)) {
            throw new IllegalArgumentException("事件类型必须是 OutboxEvent: " + event.getClass());
        }
        return new OutboxDeliveryKey(outboxEvent.getEventId(), outboxEvent.getChannel());
    }

    @Override
    protected Object extractCursor(List<?> events) {
        if (events.isEmpty()) {
            return null;
        }

        Object lastEvent = events.getLast();
        if (!(lastEvent instanceof OutboxEvent outboxEvent)) {
            throw new IllegalArgumentException("事件类型必须是 OutboxEvent: " + lastEvent.getClass());
        }

        return new OutboxCursor(outboxEvent.getTimestamp(), outboxEvent.getId());
    }
}
