package com.orion.core.event.integration;

import com.orion.core.event.data.IntegrationEventData;

/**
 * 集成事件消费者
 * 负责消费从消息队列（如 Redis Stream、Kafka）接收到的集成事件。
 *
 * @since 1.0
 */
@FunctionalInterface
public interface IntegrationEventConsumer {

    /**
     * 消费集成事件
     *
     * @param eventData 集成事件数据，包含事件 ID、Topic、Payload 等信息
     * @throws RuntimeException 如果事件处理失败，实现类应抛出异常以触发重试机制
     */
    void consume(IntegrationEventData<?> eventData) throws RuntimeException;
}
