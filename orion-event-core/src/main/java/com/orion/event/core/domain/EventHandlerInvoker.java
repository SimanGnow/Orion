package com.orion.event.core.domain;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;

import java.util.Objects;

/**
 * 领域事件处理器调用器。
 *
 * <p>仅依赖 orion-api 事件契约；事务边界由上层 Spring/Outbox 适配层管控。</p>
 *
 * <p>U4 起，领域事件与历史 IntegrationEvent 子类型共享同一业务 payload handler 注册面。</p>
 */
public class EventHandlerInvoker {
    private final EventHandlerRegistry registry;

    public EventHandlerInvoker() {
        this(new EventHandlerRegistry());
    }

    public EventHandlerInvoker(EventHandlerRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
    }

    public void registerHandler(DomainEventHandler<?> handler) {
        registry.registerHandler(handler);
    }

    /** 按显式事件类型注册处理器（用于方法级投影注册场景）。 */
    public void registerHandler(Class<?> eventType, DomainEventHandler<?> handler) {
        Objects.requireNonNull(eventType, "eventType must not be null");
        if (!DomainEvent.class.isAssignableFrom(eventType)) {
            throw new IllegalArgumentException("eventType must implement DomainEvent: " + eventType.getName());
        }
        registry.registerHandler(eventType.asSubclass(DomainEvent.class), handler);
    }

    public void handle(DomainEventEnvelope<? extends DomainEvent> eventData) {
        registry.dispatch(Objects.requireNonNull(eventData, "eventData must not be null").getPayload());
    }

    /** 返回只用于拓扑一致性比较的不透明注册面身份。 */
    public Object handlerRegistryIdentity() {
        return registry;
    }
}
