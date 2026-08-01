package com.orion.outbox.jpa.service;

import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Isolation;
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
 * <p>
 * <b>隔离级别 = {@link Isolation#READ_COMMITTED}</b>（GA-4 review followup）：
 * Outbox 表存在多个非唯一二级索引（{@code idx_outbox_state_*}），并发 UPDATE 状态字段
 * （INIT→PROCESSING→SUCCEED/FAILED）在默认 REPEATABLE_READ 下会触发 next-key lock，
 * 跨 worker 同时改写相邻索引区间可导致 InnoDB deadlock（GA-4 全量 IT 复现：
 * {@code OutboxConcurrencyIT.concurrentClaimAndSucceedPerEventProcessedExactlyOnce}）。
 * 状态推进方法均为单语句条件 UPDATE，不依赖 repeatable read 语义，
 * 切到 READ_COMMITTED 消除 gap lock 即消除该 deadlock 类。
 */
@RequiredArgsConstructor
public class JpaOutboxEventService implements OutboxEventService {

    private static final String STALE_RECOVER_REASON = "stale processing recovered";
    private static final int ERROR_MESSAGE_MAX_LENGTH = 500;

    private final OutboxEventRepository outboxEventRepository;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public boolean claim(OutboxDeliveryKey key, String workerId) {
        return outboxEventRepository.claim(key.eventId(), key.channel(), workerId, Instant.now()) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public boolean claim(OutboxDeliveryKey key, String workerId, Instant leaseExpiredBefore) {
        return outboxEventRepository.claimOrStealStale(
                key.eventId(), key.channel(), workerId, Instant.now(), leaseExpiredBefore) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public boolean markSucceed(OutboxDeliveryKey key, String workerId) {
        return outboxEventRepository.markSucceed(key.eventId(), key.channel(), workerId, Instant.now()) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public boolean markFailed(OutboxDeliveryKey key, String workerId, String errorMsg) {
        return outboxEventRepository.markFailed(
                key.eventId(), key.channel(), workerId, truncate(errorMsg, ERROR_MESSAGE_MAX_LENGTH), Instant.now()) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public boolean markParked(OutboxDeliveryKey key, String workerId, String reason) {
        return outboxEventRepository.markParked(
                key.eventId(), key.channel(), workerId, truncate(reason, ERROR_MESSAGE_MAX_LENGTH), Instant.now()) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public boolean claim(String eventId, String workerId) {
        return outboxEventRepository.claim(eventId, workerId, Instant.now()) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public boolean claim(String eventId, String workerId, Instant leaseExpiredBefore) {
        return outboxEventRepository.claimOrStealStale(eventId, workerId, Instant.now(), leaseExpiredBefore) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public boolean markSucceed(String eventId, String workerId) {
        return outboxEventRepository.markSucceed(eventId, workerId, Instant.now()) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public boolean markFailed(String eventId, String workerId, String errorMsg) {
        return outboxEventRepository.markFailed(
                eventId, workerId, truncate(errorMsg, ERROR_MESSAGE_MAX_LENGTH), Instant.now()
        ) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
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
