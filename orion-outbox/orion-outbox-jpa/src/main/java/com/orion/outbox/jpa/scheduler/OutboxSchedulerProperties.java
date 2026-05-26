package com.orion.outbox.jpa.scheduler;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Outbox 调度器配置属性
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "orion.outbox.scheduler")
public class OutboxSchedulerProperties {

    /**
     * 是否启用调度器
     */
    private boolean enabled = true;

    /**
     * 调度器执行间隔（毫秒）
     * 默认 30 秒
     */
    private long fixedDelay = 30000;

    /**
     * 初始延迟（毫秒）
     * 默认 10 秒
     */
    private long initialDelay = 10000;

    /**
     * 批次大小
     * 默认 100 条
     */
    private int batchSize = 100;

    /**
     * 查询时间窗口（秒）
     * 对于 INIT 状态的事件，超过此时间窗口才会被补偿
     * 默认 5 秒
     */
    private int lookBackSeconds = 5;

    /**
     * 分布式锁等待时间（秒）
     * 默认 5 秒
     */
    private int lockWaitTime = 5;

    /**
     * 分布式锁租约时间（秒）
     * -1 表示不自动释放（watchdog 机制）
     * 默认 -1
     */
    private int lockLeaseTime = -1;

    /**
     * P0-4: lease 时长（毫秒）
     * <p>
     * PROCESSING 行的 claim_at 超过 NOW - leaseMs 视为 lease 过期，可被任意活跃 worker 抢回。
     * 默认 30000ms = 30s，对齐 04-data-layer.md §2 与 09-execution-plan.md P0-4 验收标准。
     */
    private long leaseMs = 30_000L;
}
