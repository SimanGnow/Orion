package com.orion.outbox.core.service;

import com.orion.event.core.delivery.OutboxDeliveryKey;

import java.time.Instant;

/**
 * Outbox 事件服务接口
 * <p>
 * 状态机（P0-3 起）：
 * <pre>
 *   INIT/FAILED ──claim(workerId)──▶ PROCESSING ──markSucceed(workerId)──▶ SUCCEED
 *                                       │
 *                                       └──markFailed(workerId)──▶ FAILED
 * </pre>
 * <p>
 * 所有状态推进通过 SQL 条件 UPDATE 完成，依据 affected rows 判定成功与否；
 * 不再使用 JPA 乐观锁（@Version），改由 worker_id 抢占保证并发安全。
 */
public interface OutboxEventService {

    /** U2 per-channel variant. */
    boolean claim(OutboxDeliveryKey key, String workerId);

    /** U2 lease-aware per-channel variant. */
    boolean claim(OutboxDeliveryKey key, String workerId, Instant leaseExpiredBefore);

    /** U2 per-channel success transition. */
    boolean markSucceed(OutboxDeliveryKey key, String workerId);

    /** U2 per-channel retryable failure transition. */
    boolean markFailed(OutboxDeliveryKey key, String workerId, String errorMsg);

    /** U2 per-channel terminal non-retryable failure transition. */
    boolean markParked(OutboxDeliveryKey key, String workerId, String reason);

    /**
     * 原子地把事件从 INIT/FAILED 抢占到 PROCESSING，由 {@code workerId} 持有。
     * <p>
     * <b>Transitional compatibility bridge:</b> this String overload exists only while the pre-U2
     * listener/compensator are replaced in Tasks 7–8. New U2 production code and test support must use
     * {@link OutboxDeliveryKey}; all String overloads are deleted once those callers move to keys.
     * <p>
     * SQL 语义：UPDATE outbox_event SET state='PROCESSING', worker_id=?, claim_at=NOW()
     * WHERE event_id=? AND state IN ('INIT','FAILED')
     *
     * @param eventId  事件 ID
     * @param workerId 抢占者 ID（${HOSTNAME}#${UUID} 形式，由 P0-4 WorkerIdGenerator 统一生成）
     * @return true 表示 UPDATE 影响 1 行（抢占成功），false 表示状态不允许或已被他人持有
     */
    boolean claim(String eventId, String workerId);

    /**
     * P0-4: lease-aware 抢占 —— 在 {@link #claim(String, String)} 行为之上额外允许把
     * {@code claim_at < leaseExpiredBefore} 的 PROCESSING 行作为「原 worker 已失联」抢回。
     * <p>
     * 由 {@code CompensationScheduler} 周期调用（{@code leaseExpiredBefore = NOW - leaseMs}），
     * 让活跃 worker 接管失联实例的 PROCESSING；正常路径（{@code EventPublisherListener}）
     * 仍使用无 lease 分支的 {@link #claim(String, String)} 重载。
     *
     * @param leaseExpiredBefore PROCESSING 行的 claim_at 早于该时间视为 lease 过期
     * @return true 表示抢占成功（含新拉起 INIT/FAILED 与 lease 过期窃取）
     */
    boolean claim(String eventId, String workerId, java.time.Instant leaseExpiredBefore);

    /**
     * 把 {@code workerId} 持有的 PROCESSING 行推进到 SUCCEED。
     * <p>
     * SQL 语义：UPDATE ... SET state='SUCCEED', processed_at=NOW()
     * WHERE event_id=? AND state='PROCESSING' AND worker_id=?
     *
     * @return true 表示推进成功，false 表示已不在 PROCESSING 状态或非本 worker 持有
     */
    boolean markSucceed(String eventId, String workerId);

    /**
     * 把 {@code workerId} 持有的 PROCESSING 行推进到 FAILED。
     * <p>
     * SQL 语义：UPDATE ... SET state='FAILED', error_message=?
     * WHERE event_id=? AND state='PROCESSING' AND worker_id=?
     *
     * @return true 表示推进成功，false 表示已不在 PROCESSING 状态或非本 worker 持有
     */
    boolean markFailed(String eventId, String workerId, String errorMsg);

    /**
     * 把 {@code workerId} 名下所有 PROCESSING 行强制转为 FAILED，供启动期/手工恢复使用。
     * <p>
     * SQL 语义：UPDATE ... SET state='FAILED', error_message='stale processing recovered'
     * WHERE state='PROCESSING' AND worker_id=?
     *
     * @return 受影响行数
     */
    int recoverStaleProcessing(String workerId);
}
