package com.orion.starter.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 领域事件定时任务配置
 *
 * @author binking338
 * @date 2024/8/11
 */
@Data
@Configuration
@ConfigurationProperties("aurora.event-schedule")
public class EventScheduleProperties {
    /**
     * 补偿发送-批量查询事件数量
     */
    int compensateLimit = 10;

    /**
     * 补偿发送-最大并行线程（进程）数
     */
    int compensateMaxConcurrency = 10;

    /**
     * 补偿发送-间隔（秒）
     */
    int compensateIntervalSeconds = 60;

    /**
     * 补偿发送-CRON
     */
    String compensateCron = "0 */1 * * * ?";
}
