package com.orion.core.event.integration;

import com.orion.core.event.data.IntegrationEventData;

/**
 * 集成事件消费者
 *
 * <p>负责消费从消息队列（如 Redis Stream、Kafka）接收到的集成事件。
 * 实现类应处理：
 * <ul>
 *   <li>幂等性检查（避免重复消费）</li>
 *   <li>事件分发到对应的处理器</li>
 *   <li>错误处理和重试机制</li>
 * </ul>
 *
 * <p>该接口使用 {@code @FunctionalInterface} 标记，支持 Lambda 表达式，
 * 便于在消息监听器中使用。
 *
 * <p>示例用法：
 * <pre>{@code
 * IntegrationEventConsumer consumer = eventData -> {
 *     // 处理事件
 *     System.out.println("Received event: " + eventData.getEventId());
 * };
 * }</pre>
 *
 * @since 1.0
 */
@FunctionalInterface
public interface IntegrationEventConsumer {

    /**
     * 消费集成事件
     *
     * <p>该方法由消息队列的监听器调用，实现类负责将事件分发到
     * 对应的 {@code @IntegrationEventHandler} 处理器。
     *
     * @param eventData 集成事件数据，包含事件 ID、Topic、Payload 等信息
     * @throws RuntimeException 如果事件处理失败，实现类应抛出异常以触发重试机制
     */
    void consume(IntegrationEventData<?> eventData);
}
