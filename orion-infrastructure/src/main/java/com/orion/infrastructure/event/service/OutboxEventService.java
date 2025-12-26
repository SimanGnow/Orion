package com.orion.infrastructure.event.service;

import com.orion.infrastructure.extension.QueryDslHelper;
import com.orion.infrastructure.persistence.jpa.entity.OutboxEvent;
import com.orion.infrastructure.persistence.jpa.entity.QOutboxEvent;
import com.orion.infrastructure.persistence.jpa.repository.OutboxEventRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class OutboxEventService {
    private final OutboxEventRepository outboxEventRepository;
    QOutboxEvent outbox = QOutboxEvent.outboxEvent;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markAsPreparedByEventId(String eventId) {
        return QueryDslHelper.queryFactory()
                .update(outbox)
                .set(outbox.state, OutboxEvent.EventState.PREPARED)
                .where(
                        outbox.eventId.eq(eventId)
                                .and(outbox.state.in(OutboxEvent.EventState.INIT, OutboxEvent.EventState.FAILED))
                )
                .execute() > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markSucceedByEventId(String eventId) {
        return QueryDslHelper.queryFactory()
                .update(outbox)
                .set(outbox.state, OutboxEvent.EventState.SUCCEED)
                .set(outbox.processedAt, Instant.now())
                .where(outbox.eventId.eq(eventId)
                        .and(outbox.state.eq(OutboxEvent.EventState.PREPARED)))
                .execute() > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markFailedByEventId(String eventId, String errorMsg) {
        return QueryDslHelper.queryFactory()
                .update(outbox)
                .set(outbox.state, OutboxEvent.EventState.FAILED)
                .set(outbox.errorMessage, errorMsg)
                .where(outbox.eventId.eq(eventId))
                .execute() > 0;
    }
}
