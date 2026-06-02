package com.orion.outbox.jpa.recovery;

import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.compensator.EventCompensator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.entity.WorkerRegistryRecord;
import com.orion.outbox.jpa.repository.WorkerRegistryRepository;
import com.orion.outbox.jpa.scheduler.OutboxSchedulerProperties;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;

/**
 * Outbox 启动期回放 + 退出期标记。
 * <p>
 * 对齐 {@code doc/project-refactor-plan/04-data-layer.md §2.1} 的三条恢复路径之一：
 * 「应用启动（冷启动/滚动重启）」。
 *
 * <h3>P1 重构（2026-05）</h3>
 * <ul>
 *   <li>触发点从 {@code @PostConstruct} 改为 {@code @EventListener(ApplicationReadyEvent.class)}：
 *       生命周期回调上的 {@code @Transactional} 不保证经过 Spring AOP 代理；
 *       ApplicationReadyEvent 在所有 bean 初始化完毕后触发，事务边界可靠。</li>
 *   <li>事务边界改用显式 {@link TransactionTemplate} 包裹，不再依赖方法级 {@code @Transactional}。</li>
 *   <li>恢复完成后<b>立即</b>触发一次 {@link EventCompensator#compensate}，
 *       避免被 scheduler 的 {@code initialDelay}（默认 10s）拖到「5s 内重新发布」承诺之外。</li>
 * </ul>
 *
 * <h3>启动期闭环（onApplicationReady）</h3>
 * <ol>
 *   <li>把自身 worker_id INSERT 到 {@code worker_registry}，标记 boot_at=NOW、exited_at=null</li>
 *   <li>查询本 hostname 下 exited_at IS NULL 且不是当前 worker 的历史行 —— 这些是上次未优雅退出</li>
 *   <li>对每条历史 worker_id：把它名下卡住的 outbox PROCESSING 重置为 FAILED + 清 worker_id/claim_at</li>
 *   <li>把历史行的 exited_at 标记为 NOW，避免下次启动重复恢复</li>
 *   <li>立即触发 {@link EventCompensator#compensate}（在事务外执行，独立 tx 由 compensator 内部管理）</li>
 * </ol>
 *
 * <h3>退出期标记（@PreDestroy）</h3>
 * 把自身行的 exited_at 标记为 NOW；kill -9 不触发回调，留 exited_at=null，由下一次启动拾起。
 */
@Slf4j
public class CompensationStartupRecovery {

    private final WorkerIdGenerator workerIdGenerator;
    private final WorkerRegistryRepository workerRegistryRepository;
    private final OutboxEventService outboxEventService;
    private final EventCompensator eventCompensator;
    private final OutboxSchedulerProperties properties;
    private final TransactionTemplate txTemplate;

    public CompensationStartupRecovery(WorkerIdGenerator workerIdGenerator,
                                       WorkerRegistryRepository workerRegistryRepository,
                                       OutboxEventService outboxEventService,
                                       EventCompensator eventCompensator,
                                       OutboxSchedulerProperties properties,
                                       PlatformTransactionManager transactionManager) {
        this.workerIdGenerator = workerIdGenerator;
        this.workerRegistryRepository = workerRegistryRepository;
        this.outboxEventService = outboxEventService;
        this.eventCompensator = eventCompensator;
        this.properties = properties;
        this.txTemplate = new TransactionTemplate(transactionManager);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            txTemplate.executeWithoutResult(status -> performRecovery());
        } catch (Exception e) {
            log.error("启动期回放失败 — scheduler 周期会兜底", e);
        }
        triggerImmediateCompensate();
    }

    private void performRecovery() {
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

        // 3. 逐个回放 + 标记
        for (WorkerRegistryRecord prev : staleWorkers) {
            int affected = outboxEventService.recoverStaleProcessing(prev.getWorkerId());
            log.info("启动期回放: 上一实例 worker_id={} 的 {} 行 PROCESSING 已重置为 FAILED",
                    prev.getWorkerId(), affected);
            workerRegistryRepository.markExited(prev.getWorkerId(), now);
        }
    }

    private void triggerImmediateCompensate() {
        try {
            int compensated = eventCompensator.compensate(
                    properties.getBatchSize(), properties.getLookBackSeconds());
            if (compensated > 0) {
                log.info("启动期立即触发补偿完成: {} 个事件被处理", compensated);
            }
        } catch (Exception e) {
            log.error("启动期立即补偿失败 — 后续调度周期会兜底", e);
        }
    }

    @PreDestroy
    public void onShutdown() {
        try {
            txTemplate.executeWithoutResult(status -> {
                int updated = workerRegistryRepository.markExited(
                        workerIdGenerator.currentWorkerId(), Instant.now());
                if (updated == 1) {
                    log.info("Outbox worker 优雅退出: worker_id={}", workerIdGenerator.currentWorkerId());
                } else {
                    log.warn("Outbox worker 退出但 markExited 未命中：worker_id={}",
                            workerIdGenerator.currentWorkerId());
                }
            });
        } catch (Exception e) {
            log.error("Outbox worker 退出标记失败", e);
        }
    }
}
