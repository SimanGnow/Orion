package com.orion.infrastructure.event.bus;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;

import java.time.Duration;
import java.time.temporal.ChronoUnit;

/**
 * 配置类：异步领域事件总线参数
 */
@Data
@ConfigurationProperties(prefix = "aurora.event.async")
public class AsyncEventBusProperties {
    /**
     * 分片数量（同一分片内串行处理，同一聚合同分片）
     */
    private int shardCount = Math.max(4, Runtime.getRuntime().availableProcessors());

    /**
     * 每个分片的队列容量，<=0 表示使用无界队列
     */
    private int queueCapacity = 0;

    /**
     * 工作线程名前缀
     */
    private String threadNamePrefix = "domain-event-async-";

    /**
     * 关闭线程池时的等待时长
     */
    @DurationUnit(ChronoUnit.SECONDS)
    private Duration shutdownAwait = Duration.ofSeconds(10);
}
