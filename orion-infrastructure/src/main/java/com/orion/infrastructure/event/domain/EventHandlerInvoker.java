package com.orion.infrastructure.event.domain;

import com.orion.core.event.DomainEvent;
import com.orion.core.event.DomainEventHandler;
import com.orion.core.event.data.DomainEventData;
import com.orion.core.util.ClassUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.OrderUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
public class EventHandlerInvoker {
    private final Map<Class<?>, List<DomainEventHandler<?>>> handlerCache = new ConcurrentHashMap<>();
    
    public void registerHandler(DomainEventHandler<?> handler) {
        Class<?> eventType = ClassUtil.resolveGenericTypeClass(handler, 0, DomainEventHandler.class);
        List<DomainEventHandler<?>> handlers = handlerCache.computeIfAbsent(eventType, k -> new ArrayList<>());
        handlers.add(handler);
        log.debug("注册集成事件处理器 handler: {} eventType: {}", handler.getClass().getSimpleName(), eventType.getSimpleName());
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
    @Transactional(rollbackFor = Exception.class)
    public void handle(DomainEventData<?> eventData) {
        DomainEvent event = eventData.getPayload();
        List<DomainEventHandler<?>> handlers = handlerCache.get(event.getClass());

        if (handlers == null || handlers.isEmpty()) {
            return;
        }

        handlers.stream()
                .sorted(Comparator.comparingInt(h -> getOrder(h.getClass())))
                .forEach(handler -> ((DomainEventHandler<DomainEvent>) handler).handle(event));
    }

    private int getOrder(Class<?> handlerClass) {
        return OrderUtils.getOrder(handlerClass, Ordered.LOWEST_PRECEDENCE);
    }
}
