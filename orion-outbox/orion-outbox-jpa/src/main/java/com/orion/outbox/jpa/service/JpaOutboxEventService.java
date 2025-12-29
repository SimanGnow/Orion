package com.orion.outbox.jpa.service;

import com.orion.core.outbox.OutboxEventEntity;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * JPA实现的OutboxEvent服务
 * TODO: 恢复QueryDSL支持后,使用QueryDSL进行批量更新以提高性能
 */
@RequiredArgsConstructor
public class JpaOutboxEventService implements OutboxEventService {
    private final OutboxEventRepository outboxEventRepository;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markAsPreparedByEventId(String eventId) {
        OutboxEvent event = outboxEventRepository.findByEventId(eventId);
        if (event == null) {
            return false;
        }

        OutboxEventEntity.EventState currentState = event.getState();
        if (currentState != OutboxEventEntity.EventState.INIT && currentState != OutboxEventEntity.EventState.FAILED) {
            return false;
        }

        event.setState(OutboxEventEntity.EventState.PREPARED);
        outboxEventRepository.save(event);
        return true;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markSucceedByEventId(String eventId) {
        OutboxEvent event = outboxEventRepository.findByEventId(eventId);
        if (event == null) {
            return false;
        }

        if (event.getState() != OutboxEventEntity.EventState.PREPARED) {
            return false;
        }

        event.setState(OutboxEventEntity.EventState.SUCCEED);
        event.setProcessedAt(Instant.now());
        outboxEventRepository.save(event);
        return true;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markFailedByEventId(String eventId, String errorMsg) {
        OutboxEvent event = outboxEventRepository.findByEventId(eventId);
        if (event == null) {
            return false;
        }

        event.setState(OutboxEventEntity.EventState.FAILED);
        event.setErrorMessage(errorMsg);
        outboxEventRepository.save(event);
        return true;
    }
}
