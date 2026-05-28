package com.orion.outbox.jpa.service;

import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * JPA 实现的 {@link OutboxEventService}。
 * <p>
 * P0-3 起：所有状态推进通过 SQL 条件 UPDATE 完成，依据 affected rows 判定成功；
 * 不再使用 JPA 乐观锁，改由 {@code worker_id} 抢占保证并发安全。
 * <p>
 * 每个 UPDATE 都显式刷新 {@code updated_at}（JPQL bulk update 绕过
 * Hibernate {@code @UpdateTimestamp}）。
 */
@RequiredArgsConstructor
public class JpaOutboxEventService implements OutboxEventService {

    private static final String STALE_RECOVER_REASON = "stale processing recovered";
    private static final int ERROR_MESSAGE_MAX_LENGTH = 500;

    private final OutboxEventRepository outboxEventRepository;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claim(String eventId, String workerId) {
        return outboxEventRepository.claim(eventId, workerId, Instant.now()) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claim(String eventId, String workerId, Instant leaseExpiredBefore) {
        return outboxEventRepository.claimOrStealStale(eventId, workerId, Instant.now(), leaseExpiredBefore) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markSucceed(String eventId, String workerId) {
        return outboxEventRepository.markSucceed(eventId, workerId, Instant.now()) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean markFailed(String eventId, String workerId, String errorMsg) {
        return outboxEventRepository.markFailed(
                eventId, workerId, truncate(errorMsg, ERROR_MESSAGE_MAX_LENGTH), Instant.now()
        ) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int recoverStaleProcessing(String workerId) {
        return outboxEventRepository.recoverStaleProcessing(workerId, STALE_RECOVER_REASON, Instant.now());
    }

    private static String truncate(String message, int maxLength) {
        if (message == null) {
            return null;
        }
        return message.length() <= maxLength ? message : message.substring(0, maxLength);
    }
}
