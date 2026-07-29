package com.orion.event.core.integration;

import com.orion.api.event.data.IntegrationEventData;

/**
 * 集成事件消费者。
 *
 * <p>负责消费从消息队列（如 Redis Stream、Kafka）接收到的集成事件。
 *
 * <p>签名直接依赖 {@code com.orion.api.event.data.IntegrationEventData}，保持消费者只依赖 API 契约。</p>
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
