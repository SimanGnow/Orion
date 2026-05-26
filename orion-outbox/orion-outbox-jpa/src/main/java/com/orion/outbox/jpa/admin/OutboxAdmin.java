package com.orion.outbox.jpa.admin;

import com.orion.outbox.core.service.OutboxEventService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Outbox 运维 API。
 * <p>
 * 面向 starter/JMX/HTTP Endpoint 暴露的薄壳，供运维或排障使用：
 * 当某个 worker 在 PROCESSING 状态下进程崩溃，记录会停滞；
 * 调用 {@link #recover(String)} 可把该 worker 名下的 PROCESSING 行强制转为
 * FAILED 并清空 {@code worker_id / claim_at}，让后续补偿调度重新捡起。
 * <p>
 * 对齐 {@code doc/project-refactor-plan/04-data-layer.md §2.1} 的三条恢复路径中的
 * 「手工运维介入」入口。
 */
@Slf4j
@RequiredArgsConstructor
public class OutboxAdmin {

    private final OutboxEventService outboxEventService;

    /**
     * 强制恢复指定 worker 名下的所有 PROCESSING 记录。
     * <p>
     * SQL 语义（见 {@code OutboxEventRepository.recoverStaleProcessing}）：
     * <pre>{@code
     *   UPDATE outbox_event
     *      SET state = 'FAILED',
     *          error_message = 'stale processing recovered',
     *          worker_id = NULL,
     *          claim_at = NULL,
     *          updated_at = NOW
     *    WHERE state = 'PROCESSING' AND worker_id = :workerId
     * }</pre>
     *
     * @param workerId 待恢复的 worker 标识（${HOSTNAME}#${UUID} 形式）
     * @return 受影响行数；调用方可据此判断恢复结果
     */
    public int recover(String workerId) {
        if (workerId == null || workerId.isBlank()) {
            throw new IllegalArgumentException("workerId 不能为空");
        }
        int affected = outboxEventService.recoverStaleProcessing(workerId);
        log.info("OutboxAdmin.recover(workerId={}) → {} 行 PROCESSING 转为 FAILED", workerId, affected);
        return affected;
    }
}
