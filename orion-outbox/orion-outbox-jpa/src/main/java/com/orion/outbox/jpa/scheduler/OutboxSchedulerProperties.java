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
}
