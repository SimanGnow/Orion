package com.orion.outbox.jpa.recovery;

import com.orion.core.outbox.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.entity.WorkerRegistryRecord;
import com.orion.outbox.jpa.repository.WorkerRegistryRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Outbox 启动期回放 + 退出期标记。
 * <p>
 * 对齐 {@code doc/project-refactor-plan/04-data-layer.md §2.1} 的三条恢复路径之一：
 * 「应用启动（冷启动/滚动重启）」。
 *
 * <h3>启动期回放（@PostConstruct）</h3>
 * <ol>
 *   <li>把自身 worker_id INSERT 到 {@code worker_registry}，标记 boot_at = NOW、exited_at = null</li>
 *   <li>查询本 hostname 下 exited_at IS NULL 且不是当前 worker 的历史行 —— 这些是上次未优雅退出</li>
 *   <li>对每条历史 worker_id：把它名下卡住的 outbox PROCESSING 重置为 FAILED + 清 worker_id / claim_at
 *       （由 {@link OutboxEventService#recoverStaleProcessing} 完成）</li>
 *   <li>再把历史行的 exited_at 标记为 NOW，避免下次启动重复恢复</li>
 * </ol>
 *
 * <h3>退出期标记（@PreDestroy）</h3>
 * 把自身行的 exited_at 标记为 NOW，让下次启动知道本实例是优雅退出，无需回放。
 *
 * <p>kill -9 等异常退出场景：@PreDestroy 不会被调用，exited_at 保持 NULL，
 * 下一次本 hostname 启动时由本类 PostConstruct 拾起并恢复。
 */
@Slf4j
@RequiredArgsConstructor
public class CompensationStartupRecovery {

    private final WorkerIdGenerator workerIdGenerator;
    private final WorkerRegistryRepository workerRegistryRepository;
    private final OutboxEventService outboxEventService;

    @PostConstruct
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onStart() {
        String currentWorkerId = workerIdGenerator.currentWorkerId();
        String hostname = workerIdGenerator.currentHostname();
        Instant now = Instant.now();

        // 1. 注册自身
        WorkerRegistryRecord self = new WorkerRegistryRecord(currentWorkerId, hostname, now, null);
        workerRegistryRepository.save(self);
        log.info("Outbox worker 启动: worker_id={}, hostname={}", currentWorkerId, hostname);

        // 2. 查询本 hostname 下未优雅退出的历史 worker_id
        List<WorkerRegistryRecord> staleWorkers =
                workerRegistryRepository.findByHostnameAndExitedAtIsNullAndWorkerIdNot(hostname, currentWorkerId);
        if (staleWorkers.isEmpty()) {
            log.debug("无未优雅退出的历史 worker 需要回放");
            return;
        }

        // 3. 逐个回放
        for (WorkerRegistryRecord prev : staleWorkers) {
            int affected = outboxEventService.recoverStaleProcessing(prev.getWorkerId());
            log.info("启动期回放: 上一实例 worker_id={} 的 {} 行 PROCESSING 已重置为 FAILED",
                    prev.getWorkerId(), affected);

            // 4. 标记历史行已处理，避免下次重复回放
            workerRegistryRepository.markExited(prev.getWorkerId(), now);
        }
    }

    @PreDestroy
    public void onShutdown() {
        try {
            String currentWorkerId = workerIdGenerator.currentWorkerId();
            int updated = workerRegistryRepository.markExited(currentWorkerId, Instant.now());
            if (updated == 1) {
                log.info("Outbox worker 优雅退出: worker_id={}", currentWorkerId);
            } else {
                log.warn("Outbox worker 退出但 markExited 未命中：worker_id={}", currentWorkerId);
            }
        } catch (Exception e) {
            log.error("Outbox worker 退出标记失败", e);
        }
    }
}
