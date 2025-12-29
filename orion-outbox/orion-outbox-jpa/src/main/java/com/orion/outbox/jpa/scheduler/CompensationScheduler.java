package com.orion.outbox.jpa.scheduler;

import com.orion.core.lock.DistributedLock;
import com.orion.core.lock.LockAdapter;
import com.orion.outbox.core.compensator.EventCompensator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Outbox 补偿调度器
 * <p>
 * 定期执行事件补偿任务，处理失败或未成功发布的事件
 * </p>
 */
@Slf4j
@RequiredArgsConstructor
@EnableConfigurationProperties(OutboxSchedulerProperties.class)
@ConditionalOnProperty(prefix = "orion.outbox.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class CompensationScheduler {

    private final EventCompensator eventCompensator;
    private final DistributedLock distributedLock;
    private final OutboxSchedulerProperties properties;

    private static final String LOCK_KEY = "outbox:compensation:scheduler";

    /**
     * 定时补偿任务
     * <p>
     * 使用分布式锁确保在分布式环境下只有一个实例执行补偿任务
     * </p>
     */
    @Scheduled(
            fixedDelayString = "${orion.outbox.scheduler.fixed-delay:30000}",
            initialDelayString = "${orion.outbox.scheduler.initial-delay:10000}"
    )
    public void compensate() {
        LockAdapter lock = null;
        try {
            lock = distributedLock.tryAcquire(
                    LOCK_KEY,
                    properties.getLockWaitTime(),
                    properties.getLockLeaseTime(),
                    TimeUnit.SECONDS
            );

            if (lock == null) {
                log.debug("获取补偿调度锁失败，跳过本次执行");
                return;
            }

            log.debug("开始执行事件补偿任务");
            int compensatedCount = eventCompensator.compensate(
                    properties.getBatchSize(),
                    properties.getLookBackSeconds()
            );
            log.info("事件补偿任务完成，处理事件数: {}", compensatedCount);

        } catch (Exception e) {
            log.error("事件补偿任务执行异常", e);
        } finally {
            if (lock != null) {
                try {
                    distributedLock.release(lock);
                } catch (Exception e) {
                    log.error("释放补偿调度锁失败", e);
                }
            }
        }
    }

    /**
     * 手动触发补偿
     * <p>
     * 提供手动触发接口，用于运维或管理界面调用
     * </p>
     *
     * @return 补偿的事件数量
     */
    public int manualCompensate() {
        log.info("手动触发事件补偿");
        return eventCompensator.compensate(
                properties.getBatchSize(),
                properties.getLookBackSeconds()
        );
    }
}
