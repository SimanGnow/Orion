package com.orion.outbox.jpa.repository;

import com.orion.core.outbox.OutboxEventEntity;
import com.orion.outbox.jpa.entity.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * OutboxEvent 的 Spring Data JPA Repository。
 * <p>
 * 内部使用，对外通过 {@code JpaOutboxRepository} 暴露。
 */
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    OutboxEvent findByEventId(String eventId);

    List<OutboxEvent> findByStateAndNextRetryAtBefore(OutboxEventEntity.EventState state, Instant time);

    List<OutboxEvent> findByState(OutboxEventEntity.EventState state);

    // ========== P0-3 条件 UPDATE（worker_id 抢占模型） ==========

    /**
     * 原子抢占：INIT/FAILED → PROCESSING（同时写 worker_id 与 claim_at）。
     *
     * @return 影响行数，1 表示抢占成功，0 表示状态不允许或行不存在
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state    = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING,
                e.workerId = :workerId,
                e.claimAt  = :claimAt
            WHERE e.eventId = :eventId
              AND (e.state = com.orion.core.outbox.OutboxEventEntity.EventState.INIT
                OR e.state = com.orion.core.outbox.OutboxEventEntity.EventState.FAILED)
            """)
    int claim(@Param("eventId") String eventId,
              @Param("workerId") String workerId,
              @Param("claimAt") Instant claimAt);

    /**
     * 推进到 SUCCEED：仅当本 worker 持有的 PROCESSING 行才成功。
     *
     * @return 影响行数，1 表示推进成功
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state       = com.orion.core.outbox.OutboxEventEntity.EventState.SUCCEED,
                e.processedAt = :processedAt
            WHERE e.eventId = :eventId
              AND e.state   = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING
              AND e.workerId = :workerId
            """)
    int markSucceed(@Param("eventId") String eventId,
                    @Param("workerId") String workerId,
                    @Param("processedAt") Instant processedAt);

    /**
     * 推进到 FAILED：仅当本 worker 持有的 PROCESSING 行才成功。
     *
     * @return 影响行数，1 表示推进成功
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state        = com.orion.core.outbox.OutboxEventEntity.EventState.FAILED,
                e.errorMessage = :errorMsg
            WHERE e.eventId = :eventId
              AND e.state   = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING
              AND e.workerId = :workerId
            """)
    int markFailed(@Param("eventId") String eventId,
                   @Param("workerId") String workerId,
                   @Param("errorMsg") String errorMsg);

    /**
     * 手工恢复：把指定 worker 名下所有 PROCESSING 行强制转 FAILED。
     * 启动期回放 / 运维手工恢复使用；不校验 lease 时长。
     *
     * @return 受影响行数
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state        = com.orion.core.outbox.OutboxEventEntity.EventState.FAILED,
                e.errorMessage = :errorMsg
            WHERE e.state   = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING
              AND e.workerId = :workerId
            """)
    int recoverStaleProcessing(@Param("workerId") String workerId,
                               @Param("errorMsg") String errorMsg);
}
