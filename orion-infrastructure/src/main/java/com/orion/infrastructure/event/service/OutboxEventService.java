package com.orion.infrastructure.event.service;

import com.orion.infrastructure.persistence.jpa.entity.OutboxEvent;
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

    @PersistenceContext
    private EntityManager entityManager;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markAsPreparedByEventId(String eventId) {
        int updated = entityManager.createQuery(
                "UPDATE OutboxEvent o SET o.state = :prepared " +
                "WHERE o.eventId = :eventId " +
                "AND o.state IN (:init, :failed)")
                .setParameter("prepared", OutboxEvent.EventState.PREPARED)
                .setParameter("eventId", eventId)
                .setParameter("init", OutboxEvent.EventState.INIT)
                .setParameter("failed", OutboxEvent.EventState.FAILED)
                .executeUpdate();
        return updated > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markSucceedByEventId(String eventId) {
        int updated = entityManager.createQuery(
                "UPDATE OutboxEvent o SET o.state = :succeed, o.processedAt = :now " +
                "WHERE o.eventId = :eventId " +
                "AND o.state = :prepared")
                .setParameter("succeed", OutboxEvent.EventState.SUCCEED)
                .setParameter("now", Instant.now())
                .setParameter("eventId", eventId)
                .setParameter("prepared", OutboxEvent.EventState.PREPARED)
                .executeUpdate();
        return updated > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markFailedByEventId(String eventId, String errorMsg) {
        int updated = entityManager.createQuery(
                "UPDATE OutboxEvent o SET o.state = :failed, o.errorMessage = :errorMsg " +
                "WHERE o.eventId = :eventId")
                .setParameter("failed", OutboxEvent.EventState.FAILED)
                .setParameter("errorMsg", errorMsg)
                .setParameter("eventId", eventId)
                .executeUpdate();
        return updated > 0;
    }
}
