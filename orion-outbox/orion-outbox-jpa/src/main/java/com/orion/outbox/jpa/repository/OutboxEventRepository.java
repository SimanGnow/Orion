package com.orion.outbox.jpa.repository;

import com.orion.core.outbox.OutboxEventEntity;
import com.orion.event.core.delivery.Channel;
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
 * <p>
 * <b>JPQL bulk UPDATE 绕过 Hibernate {@code @UpdateTimestamp}，
 * 因此每个条件 UPDATE 都显式维护 {@code updatedAt} 字段</b>（与
 * {@code doc/project-refactor-plan/04-data-layer.md §2} 的 {@code updated_at = NOW(3)} 对齐）。
 */
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    OutboxEvent findByEventId(String eventId);

    OutboxEvent findByEventIdAndChannel(String eventId, Channel channel);

    List<OutboxEvent> findByStateAndNextRetryAtBefore(OutboxEventEntity.EventState state, Instant time);

    List<OutboxEvent> findByState(OutboxEventEntity.EventState state);

    // ========== P0-3 条件 UPDATE（worker_id 抢占模型） ==========

    /** Legacy single-row update retained only until the key-only listener and compensator replace its callers. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state     = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING,
                e.workerId  = :workerId,
                e.claimAt   = :now,
                e.updatedAt = :now
            WHERE e.eventId = :eventId
              AND (e.state = com.orion.core.outbox.OutboxEventEntity.EventState.INIT
                OR e.state = com.orion.core.outbox.OutboxEventEntity.EventState.FAILED)
            """)
    int claim(@Param("eventId") String eventId,
              @Param("workerId") String workerId,
              @Param("now") Instant now);

    /**
     * 原子抢占：INIT/FAILED → PROCESSING（同时写 worker_id / claim_at / updated_at）。
     *
     * @return 影响行数，1 表示抢占成功，0 表示状态不允许或行不存在
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state     = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING,
                e.workerId  = :workerId,
                e.claimAt   = :now,
                e.updatedAt = :now
            WHERE e.eventId = :eventId
              AND e.channel = :channel
              AND (e.state = com.orion.core.outbox.OutboxEventEntity.EventState.INIT
                OR e.state = com.orion.core.outbox.OutboxEventEntity.EventState.FAILED)
            """)
    int claim(@Param("eventId") String eventId,
              @Param("channel") Channel channel,
              @Param("workerId") String workerId,
              @Param("now") Instant now);

    /** Legacy lease-aware single-row update retained only until the key-only compensator is active. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state     = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING,
                e.workerId  = :workerId,
                e.claimAt   = :now,
                e.updatedAt = :now
            WHERE e.eventId = :eventId
              AND (
                   e.state = com.orion.core.outbox.OutboxEventEntity.EventState.INIT
                OR e.state = com.orion.core.outbox.OutboxEventEntity.EventState.FAILED
                OR (e.state = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING
                    AND e.claimAt < :leaseExpiredBefore)
              )
            """)
    int claimOrStealStale(@Param("eventId") String eventId,
                          @Param("workerId") String workerId,
                          @Param("now") Instant now,
                          @Param("leaseExpiredBefore") Instant leaseExpiredBefore);

    /**
     * lease-aware 抢占（P0-4）：在 {@link #claim} 之外，额外允许把 {@code claim_at < :leaseExpiredBefore}
     * 的 PROCESSING 行作为「lease 过期、原 worker 已宕」抢回；新 worker_id 与 claim_at 覆写原值。
     * <p>
     * 配合 {@code CompensationScheduler} 周期调用，自动接管失联实例的卡顿 PROCESSING。
     *
     * @return 影响行数，1 表示抢占成功（含新拉起 INIT/FAILED 与 lease 过期窃取两种情形）
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state     = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING,
                e.workerId  = :workerId,
                e.claimAt   = :now,
                e.updatedAt = :now
            WHERE e.eventId = :eventId
              AND e.channel = :channel
              AND (
                   e.state = com.orion.core.outbox.OutboxEventEntity.EventState.INIT
                OR e.state = com.orion.core.outbox.OutboxEventEntity.EventState.FAILED
                OR (e.state = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING
                    AND e.claimAt < :leaseExpiredBefore)
              )
            """)
    int claimOrStealStale(@Param("eventId") String eventId,
                          @Param("channel") Channel channel,
                          @Param("workerId") String workerId,
                          @Param("now") Instant now,
                          @Param("leaseExpiredBefore") Instant leaseExpiredBefore);

    /** Legacy single-row success update retained only until the key-only listener is active. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state       = com.orion.core.outbox.OutboxEventEntity.EventState.SUCCEED,
                e.processedAt = :now,
                e.updatedAt   = :now
            WHERE e.eventId = :eventId
              AND e.state   = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING
              AND e.workerId = :workerId
            """)
    int markSucceed(@Param("eventId") String eventId,
                    @Param("workerId") String workerId,
                    @Param("now") Instant now);

    /**
     * 推进到 SUCCEED：仅当本 worker 持有的 PROCESSING 行才成功。
     * 保留 worker_id / claim_at 作为审计痕迹，不清空。
     *
     * @return 影响行数，1 表示推进成功
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state       = com.orion.core.outbox.OutboxEventEntity.EventState.SUCCEED,
                e.processedAt = :now,
                e.updatedAt   = :now
            WHERE e.eventId = :eventId
              AND e.channel = :channel
              AND e.state   = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING
              AND e.workerId = :workerId
            """)
    int markSucceed(@Param("eventId") String eventId,
                    @Param("channel") Channel channel,
                    @Param("workerId") String workerId,
                    @Param("now") Instant now);

    /** Legacy single-row failure update retained only until the key-only listener and compensator are active. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state        = com.orion.core.outbox.OutboxEventEntity.EventState.FAILED,
                e.errorMessage = :errorMsg,
                e.updatedAt    = :now
            WHERE e.eventId = :eventId
              AND e.state   = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING
              AND e.workerId = :workerId
            """)
    int markFailed(@Param("eventId") String eventId,
                   @Param("workerId") String workerId,
                   @Param("errorMsg") String errorMsg,
                   @Param("now") Instant now);

    /**
     * 推进到 FAILED：仅当本 worker 持有的 PROCESSING 行才成功。
     * 保留 worker_id / claim_at 作为审计痕迹，不清空；下一次 claim 会原子覆写。
     *
     * @return 影响行数，1 表示推进成功
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state        = com.orion.core.outbox.OutboxEventEntity.EventState.FAILED,
                e.errorMessage = :errorMsg,
                e.updatedAt    = :now
            WHERE e.eventId = :eventId
              AND e.channel = :channel
              AND e.state   = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING
              AND e.workerId = :workerId
            """)
    int markFailed(@Param("eventId") String eventId,
                   @Param("channel") Channel channel,
                   @Param("workerId") String workerId,
                   @Param("errorMsg") String errorMsg,
                   @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state        = com.orion.core.outbox.OutboxEventEntity.EventState.PARKED,
                e.errorMessage = :reason,
                e.updatedAt    = :now
            WHERE e.eventId = :eventId
              AND e.channel = :channel
              AND e.state   = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING
              AND e.workerId = :workerId
            """)
    int markParked(@Param("eventId") String eventId,
                   @Param("channel") Channel channel,
                   @Param("workerId") String workerId,
                   @Param("reason") String reason,
                   @Param("now") Instant now);

    /**
     * 手工恢复：把指定 worker 名下所有 PROCESSING 行强制转 FAILED，
     * 同时 <b>清空 worker_id / claim_at</b>（对齐 04-data-layer.md §2.1 启动期回放 SQL）。
     * 启动期回放 / 运维手工恢复使用；不校验 lease 时长。
     *
     * @return 受影响行数
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE OutboxEvent e
            SET e.state        = com.orion.core.outbox.OutboxEventEntity.EventState.FAILED,
                e.errorMessage = :errorMsg,
                e.workerId     = NULL,
                e.claimAt      = NULL,
                e.updatedAt    = :now
            WHERE e.state   = com.orion.core.outbox.OutboxEventEntity.EventState.PROCESSING
              AND e.workerId = :workerId
            """)
    int recoverStaleProcessing(@Param("workerId") String workerId,
                               @Param("errorMsg") String errorMsg,
                               @Param("now") Instant now);
}
