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
    public List<?> findNextRetry(Object cursor, int batchSize, int lookBackSeconds, Instant leaseExpiredBefore) {
        OutboxCursor outboxCursor = cursor instanceof OutboxCursor ? (OutboxCursor) cursor : null;
        Instant lastTimestamp = outboxCursor != null ? outboxCursor.timestamp() : null;
        Long lastId = outboxCursor != null ? outboxCursor.id() : null;

        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<OutboxEvent> query = cb.createQuery(OutboxEvent.class);
        Root<OutboxEvent> root = query.from(OutboxEvent.class);

        Instant now = Instant.now();
        Instant initThreshold = Instant.now().minusSeconds(lookBackSeconds);

        List<Predicate> predicates = new ArrayList<>();

        // 状态条件:
        //   ① INIT 且 timestamp 已过 lookBackSeconds（防止刚提交的事件被竞争）
        //   ② FAILED（任意时间窗口）
        //   ③ P0-4: PROCESSING 且 claim_at 早于 leaseExpiredBefore（lease 过期）
        Predicate initCondition = cb.and(
                cb.equal(root.get("state"), OutboxEventEntity.EventState.INIT),
                cb.lessThan(root.get("timestamp"), initThreshold)
        );
        Predicate failedCondition = cb.equal(root.get("state"), OutboxEventEntity.EventState.FAILED);
        Predicate leaseExpiredCondition = cb.and(
                cb.equal(root.get("state"), OutboxEventEntity.EventState.PROCESSING),
                cb.lessThan(root.get("claimAt"), leaseExpiredBefore)
        );
        predicates.add(cb.or(initCondition, failedCondition, leaseExpiredCondition));
        // Keep the terminal semantics explicit even though the candidate disjunction above currently excludes it.
        // This prevents a future retry-state expansion from accidentally re-enabling automatic dispatch of PARKED rows.
        predicates.add(cb.notEqual(root.get("state"), OutboxEventEntity.EventState.PARKED));

        // 下次重试时间条件（仅约束非 PROCESSING 路径，PROCESSING 抢回不看 next_retry_at）
        Predicate nextRetryGate = cb.or(
                cb.equal(root.get("state"), OutboxEventEntity.EventState.PROCESSING),
                cb.isNull(root.get("nextRetryAt")),
                cb.lessThan(root.get("nextRetryAt"), now)
        );
        predicates.add(nextRetryGate);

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
                .filter(event -> {
                    // PROCESSING（lease 过期）直接通过，由 claimOrStealStale 原子抢回；retry_count 不在此处递增
                    if (event.getState() == OutboxEventEntity.EventState.PROCESSING) {
                        return true;
                    }
                    // INIT/FAILED 走 prepareForRetry 流程（递增 retry_count + 计算 next_retry_at）
                    return event.prepareForRetry();
                })
                .toList();

        outboxEventRepository.saveAll(outboxEventList);

        return retryableEvents;
    }
}
