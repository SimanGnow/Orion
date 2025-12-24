package com.orion.starter.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Aurora DDD Framework Configuration Properties
 * 
 * @author siman
 * @since 2023/6/1
 */
@Data
@ConfigurationProperties(prefix = "aurora")
public class AuroraProperties {

    /**
     * 事件总线配置
     */
    private EventBus eventBus = new EventBus();

    /**
     * 事件存储配置
     */
    private EventStore eventStore = new EventStore();

    /**
     * 线程池配置
     */
    private ThreadPool threadPool = new ThreadPool();

    /**
     * 事件总线配置
     */
    @Data
    public static class EventBus {
        /**
         * 是否启用事件总线
         */
        private boolean enabled = true;

        /**
         * 事件总线类型：memory, kafka, rabbitmq
         */
        private String type = "memory";

        /**
         * 异步处理事件
         */
        private boolean async = true;

        /**
         * 事件处理超时时间（毫秒）
         */
        private long timeout = 30000;
    }

    /**
     * 事件存储配置
     */
    @Data
    public static class EventStore {
        /**
         * 是否启用事件存储
         */
        private boolean enabled = true;

        /**
         * 事件存储类型：jpa, mongodb, redis
         */
        private String type = "jpa";

        /**
         * 批量保存大小
         */
        private int batchSize = 100;

        /**
         * 事件保留天数
         */
        private int retentionDays = 365;

        /**
         * 是否启用事件压缩
         */
        private boolean compression = false;
    }

    /**
     * 线程池配置
     */
    @Data
    public static class ThreadPool {
        /**
         * 核心线程数
         */
        private int corePoolSize = 5;

        /**
         * 最大线程数
         */
        private int maxPoolSize = 20;

        /**
         * 队列容量
         */
        private int queueCapacity = 1000;

        /**
         * 线程空闲时间（秒）
         */
        private int keepAliveSeconds = 60;

        /**
         * 线程名前缀
         */
        private String threadNamePrefix = "aurora-event-";

        /**
         * 是否等待任务完成后再关闭
         */
        private boolean waitForTasksToCompleteOnShutdown = true;

        /**
         * 等待任务完成的最大时间（秒）
         */
        private int awaitTerminationSeconds = 60;
    }
}
