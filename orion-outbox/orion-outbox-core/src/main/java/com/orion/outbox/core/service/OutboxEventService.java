package com.orion.outbox.core.service;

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

    /**
     * 原子地把事件从 INIT/FAILED 抢占到 PROCESSING，由 {@code workerId} 持有。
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
