package com.orion.core.event.domain;

import com.orion.core.event.DomainEvent;
import com.orion.core.event.DomainEventHandler;
import com.orion.api.event.data.DomainEventData;
import com.orion.core.kit.ClassKit;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 领域事件处理器调用器。
 * <p>
 * orion-core 纯逻辑层不使用 {@code @Transactional}——事务边界由上层
 * （orion-spring 的 {@code EventPublisherListener}）管控。
 * <p>
 * 排序：优先使用 Spring {@code @Order} 注解（若 spring-core 在 classpath），
 * 无注解时回退到 {@link Ordered#LOWEST_PRECEDENCE}。
 */
@Slf4j
public class EventHandlerInvoker {
    private static final int LOWEST_PRECEDENCE = Integer.MAX_VALUE;
    private final Map<Class<?>, List<DomainEventHandler<?>>> handlerCache = new ConcurrentHashMap<>();

    public void registerHandler(DomainEventHandler<?> handler) {
        Class<?> eventType = ClassKit.resolveGenericTypeClass(handler, 0, DomainEventHandler.class);
        List<DomainEventHandler<?>> handlers = handlerCache.computeIfAbsent(eventType, k -> new ArrayList<>());
        handlers.add(handler);
        log.debug("注册领域事件处理器 handler: {} eventType: {}", handler.getClass().getSimpleName(), eventType.getSimpleName());
    }

    /**
     * 按显式事件类型注册处理器（用于方法级投影注册场景）
     */
    public void registerHandler(Class<?> eventType, DomainEventHandler<?> handler) {
        List<DomainEventHandler<?>> handlers = handlerCache.computeIfAbsent(eventType, k -> new ArrayList<>());
        handlers.add(handler);
        log.debug("注册领域事件处理器 handler: {} eventType: {}", handler.getClass().getSimpleName(), eventType.getSimpleName());
    }

    @SuppressWarnings("unchecked")
    public void handle(DomainEventData<?> eventData) {
        DomainEvent event = (DomainEvent) eventData.getPayload();
        List<DomainEventHandler<?>> handlers = handlerCache.get(event.getClass());

        if (handlers == null || handlers.isEmpty()) {
            return;
        }

        handlers.stream()
                .sorted(Comparator.comparingInt(h -> getOrder(h.getClass())))
                .forEach(handler -> ((DomainEventHandler<DomainEvent>) handler).handle(event));
    }

    private int getOrder(Class<?> handlerClass) {
        return OrderResolver.getOrder(handlerClass, LOWEST_PRECEDENCE);
    }
}
