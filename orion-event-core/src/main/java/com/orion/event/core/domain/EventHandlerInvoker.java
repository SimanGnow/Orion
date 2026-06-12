package com.orion.event.core.domain;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventData;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 领域事件处理器调用器。
 *
 * <p>仅依赖 orion-api 事件契约；事务边界由上层 Spring/Outbox 适配层管控。</p>
 */
@Slf4j
public class EventHandlerInvoker {
    private static final int LOWEST_PRECEDENCE = Integer.MAX_VALUE;
    private final Map<Class<?>, List<DomainEventHandler<?>>> handlerCache = new ConcurrentHashMap<>();

    public void registerHandler(DomainEventHandler<?> handler) {
        Class<?> eventType = DomainEventHandlerTypeResolver.resolve(handler);
        registerHandler(eventType, handler);
    }

    /**
     * 按显式事件类型注册处理器（用于方法级投影注册场景）。
     */
    public void registerHandler(Class<?> eventType, DomainEventHandler<?> handler) {
        List<DomainEventHandler<?>> handlers = handlerCache.computeIfAbsent(eventType, key -> new ArrayList<>());
        handlers.add(handler);
        log.debug("注册领域事件处理器 handler: {} eventType: {}",
                handler.getClass().getSimpleName(), eventType.getSimpleName());
    }

    @SuppressWarnings("unchecked")
    public void handle(DomainEventData<?> eventData) {
        DomainEvent event = eventData.getPayload();
        List<DomainEventHandler<?>> handlers = handlerCache.get(event.getClass());

        if (handlers == null || handlers.isEmpty()) {
            return;
        }

        handlers.stream()
                .sorted(Comparator.comparingInt(handler -> OrderResolver.getOrder(
                        handler.getClass(), LOWEST_PRECEDENCE)))
                .forEach(handler -> ((DomainEventHandler<DomainEvent>) handler).handle(event));
    }
}
