package com.orion.event.core.integration;

import com.orion.api.event.IntegrationEvent;

/**
 * 集成事件 topic → 类型 解析器。
 *
 * <p>消息从 Redis Stream / Kafka 反序列化时，listener 需要知道每个 topic 对应的具体
 * {@link IntegrationEvent} 子类才能：
 * <ul>
 *   <li>正确反序列化 payload 到 typed event</li>
 *   <li>让 {@code IntegrationEventHandlerInvoker} 通过 {@code payload.getClass()} 派发到注册的 handler</li>
 * </ul>
 * 没有 typed payload，handler 不会被调用，消息会被静默 ACK 丢弃。
 *
 * <p>P1-9 Step 3 (2/2)：从 {@code com.orion.core.event.integration.IntegrationEventTypeResolver}
 * 迁入 orion-event-core；返回类型绑定 {@code com.orion.api.event.IntegrationEvent}（pure contract），
 * 切断对 orion-core 的依赖。orion-core 中的 {@code IntegrationEvent} 抽象类已 implements api 契约，
 * 既有 resolver 实现（如 {@code TopicRegistry}）扫描 api 契约子类即可。
 * 旧位置保留 {@code @Deprecated extends} 兼容壳（重写方法以协变缩窄返回类型）。</p>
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
