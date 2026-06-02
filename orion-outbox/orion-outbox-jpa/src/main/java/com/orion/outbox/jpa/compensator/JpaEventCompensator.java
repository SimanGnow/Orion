package com.orion.outbox.jpa.compensator;

import com.orion.event.bus.EventBus;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.compensator.CompensationExecutor;
import com.orion.outbox.core.service.OutboxEventMapper;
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

    public JpaEventCompensator(EventBus eventBus,
                               OutboxFindNextRetry findNextRetry,
                               OutboxEventService eventService,
                               OutboxEventMapper eventMapper,
                               WorkerIdGenerator workerIdGenerator,
                               long leaseMs) {
        super(eventBus, findNextRetry, eventService, eventMapper, workerIdGenerator, leaseMs);
    }

    @Override
    protected List<?> findNextRetryBatch(Object cursor, int batchSize, int lookBackSeconds, java.time.Instant leaseExpiredBefore) {
        return findNextRetry.findNextRetry(cursor, batchSize, lookBackSeconds, leaseExpiredBefore);
    }

    @Override
    protected String extractEventId(Object event) {
        if (!(event instanceof OutboxEvent outboxEvent)) {
            throw new IllegalArgumentException("事件类型必须是 OutboxEvent: " + event.getClass());
        }
        return outboxEvent.getEventId();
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
