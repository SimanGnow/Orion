package com.orion.core.event.integration;

/**
 * 集成事件 topic → 类型 解析器。
 * <p>
 * P0-7 P1 修复：消息从 Redis Stream 反序列化时，listener 需要知道每个 topic 对应的
 * 具体 {@link IntegrationEvent} 子类才能：
 * <ul>
 *   <li>正确反序列化 payload 到 typed event</li>
 *   <li>让 {@code IntegrationEventHandlerInvoker} 通过 payload.getClass() 派发到注册的 handler</li>
 * </ul>
 * 没有 typed payload，handler 不会被调用，消息会被静默 ACK 丢弃。
 * <p>
 * 默认实现：{@code TopicRegistry} 同时实现 {@link IntegrationEventTopicProvider} 与本接口，
 * 在扫描 IntegrationEvent 子类时维护 topic→class 映射。
 */
public interface IntegrationEventTypeResolver {

    /**
     * 根据 topic 名称解析对应的 IntegrationEvent 具体类。
     *
     * @param topic 集成事件 topic 名称
     * @return 注册的具体 IntegrationEvent 子类；如果未注册返回 null
     */
    Class<? extends IntegrationEvent> resolveType(String topic);
}
