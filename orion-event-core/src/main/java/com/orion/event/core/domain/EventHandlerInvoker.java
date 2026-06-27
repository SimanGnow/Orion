package com.orion.event.core.domain;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.IntegrationEvent;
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
 *
 * <p>P3-1a-2（ADR-0004 §2.6，站点 #6 守卫）：类型合并后 {@code DomainEventHandler<E extends DomainEvent>}
 * 上界接纳集成事件子类型，{@code DomainEventHandler<集成事件>} 成合法泛型——本注册器在注册期 fail-fast
 * 拒绝此类注册（resolved 事件类型 IS-A {@link IntegrationEvent} 即抛 {@link IllegalStateException}）。
 * 裁决：P3-3 单总线前禁止「集成事件走领域 handler 链」，集成事件 handler 仍用 {@code IntegrationHandler}。</p>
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
     *
     * <p>P3-1a-2 站点 #6 守卫：本方法是所有 handler 注册的汇聚点（{@link #registerHandler(DomainEventHandler)}
     * 解析后调用本方法；{@code DomainProjectionRegistrar} 也走本方法）。在此统一检查 resolved 事件类型
     * 是否 IS-A {@link IntegrationEvent}，是则 fail-fast。</p>
     */
    public void registerHandler(Class<?> eventType, DomainEventHandler<?> handler) {
        // P3-1a-2（ADR-0004 §2.6）：P3-3 单总线前禁止 DomainEventHandler<集成事件子类型>
        if (IntegrationEvent.class.isAssignableFrom(eventType)) {
            throw new IllegalStateException(
                    "DomainEventHandler<集成事件子类型> 在 P3-3 单总线前禁止注册（resolved eventType="
                            + eventType.getName() + " IS-A api.IntegrationEvent）。"
                            + "集成事件 handler 请用 IntegrationHandler；统一 handler 入口属 P3-3 单总线语义。"
                            + "裁决：ADR-0004 §2.6 / 09-P3-1a §8 #9。"
            );
        }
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
