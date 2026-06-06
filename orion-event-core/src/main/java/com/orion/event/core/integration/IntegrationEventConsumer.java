package com.orion.event.core.integration;

import com.orion.api.event.data.IntegrationEventData;

/**
 * 集成事件消费者。
 *
 * <p>负责消费从消息队列（如 Redis Stream、Kafka）接收到的集成事件。
 *
 * <p>P1-9 Step 3 (2/2)：从 {@code com.orion.core.event.integration.IntegrationEventConsumer} 迁入
 * orion-event-core；签名改为依赖 {@code com.orion.api.event.data.IntegrationEventData}
 * （api 纯契约），切断对 {@code com.orion.core.event.data.IntegrationEventData}（自身已 @Deprecated）
 * 的依赖。旧位置保留 {@code @Deprecated extends} 兼容壳。</p>
 *
 * @since 1.0
 */
@FunctionalInterface
public interface IntegrationEventConsumer {

    /**
     * 消费集成事件。
     *
     * @param eventData 集成事件数据，包含事件 ID、Topic、Payload 等信息
     * @throws RuntimeException 如果事件处理失败，实现类应抛出异常以触发重试机制
     */
    void consume(IntegrationEventData<?> eventData) throws RuntimeException;
}
