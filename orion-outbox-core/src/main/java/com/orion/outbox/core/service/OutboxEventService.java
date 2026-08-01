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
     * 把 {@code workerId} 名下所有 PROCESSING 行强制转为 FAILED，供启动期/手工恢复使用。
     * <p>
     * SQL 语义：UPDATE ... SET state='FAILED', error_message='stale processing recovered'
     * WHERE state='PROCESSING' AND worker_id=?
     *
     * @return 受影响行数
     */
    int recoverStaleProcessing(String workerId);
}
