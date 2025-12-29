package com.orion.starter.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @author siman
 * @since 2025/6/1
 */
@Data
@ConfigurationProperties(prefix = "orion")
public class OrionProperties {

    /**
     * 事件总线配置
     */
    private EventBus eventBus = new EventBus();

    /**
     * 事件存储配置
     */
    private EventStore eventStore = new EventStore();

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
}
