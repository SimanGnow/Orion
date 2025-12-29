package com.orion.outbox.jpa.service;

import com.orion.core.outbox.OutboxEventEntity;
import com.orion.outbox.core.service.OutboxFindNextRetry;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import jakarta.annotation.Resource;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.*;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * JPA 实现的 Outbox 查询服务
 * 使用 Criteria API 进行类型安全的查询
 */
public class JpaOutboxFindNextRetry implements OutboxFindNextRetry {

    @Resource
    private OutboxEventRepository outboxEventRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public List<?> findNextRetry(Object cursor, int batchSize, int lookBackSeconds) {
        OutboxCursor outboxCursor = cursor instanceof OutboxCursor ? (OutboxCursor) cursor : null;
        Instant lastTimestamp = outboxCursor != null ? outboxCursor.timestamp() : null;
        Long lastId = outboxCursor != null ? outboxCursor.id() : null;

        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<OutboxEvent> query = cb.createQuery(OutboxEvent.class);
        Root<OutboxEvent> root = query.from(OutboxEvent.class);

        Instant now = Instant.now();
        Instant initThreshold = Instant.now().minusSeconds(lookBackSeconds);

        List<Predicate> predicates = new ArrayList<>();

        // 状态条件: INIT (超过lookBackSeconds秒前) 或 FAILED
        Predicate initCondition = cb.and(
                cb.equal(root.get("state"), OutboxEventEntity.EventState.INIT),
                cb.lessThan(root.get("timestamp"), initThreshold)
        );
        Predicate failedCondition = cb.equal(root.get("state"), OutboxEventEntity.EventState.FAILED);
        predicates.add(cb.or(initCondition, failedCondition));

        // 下次重试时间条件
        Predicate nextRetryCondition = cb.or(
                cb.isNull(root.get("nextRetryAt")),
                cb.lessThan(root.get("nextRetryAt"), now)
        );
        predicates.add(nextRetryCondition);

        // 重试次数条件
        predicates.add(cb.lessThan(root.get("retryCount"), root.get("maxRetries")));

        // 分页条件
        if (lastTimestamp != null && lastId != null) {
            Predicate timestampGreater = cb.greaterThan(root.get("timestamp"), lastTimestamp);
            Predicate timestampEqualAndIdGreater = cb.and(
                    cb.equal(root.get("timestamp"), lastTimestamp),
                    cb.greaterThan(root.get("id"), lastId)
            );
            predicates.add(cb.or(timestampGreater, timestampEqualAndIdGreater));
        }

        query.where(predicates.toArray(new Predicate[0]))
                .orderBy(
                        cb.asc(root.get("timestamp")),
                        cb.asc(root.get("id"))
                );

        List<OutboxEvent> outboxEventList = entityManager.createQuery(query)
                .setMaxResults(batchSize)
                .getResultList();

        if (outboxEventList.isEmpty()) {
            return Collections.emptyList();
        }

        List<OutboxEvent> retryableEvents = outboxEventList.stream()
                .filter(OutboxEvent::prepareForRetry)
                .toList();

        outboxEventRepository.saveAll(outboxEventList);

        return retryableEvents;
    }
}
