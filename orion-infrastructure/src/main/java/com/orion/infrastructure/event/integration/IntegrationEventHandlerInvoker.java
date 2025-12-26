package com.orion.infrastructure.event.integration;

import com.orion.core.event.IntegrationEvent;
import com.orion.core.event.IntegrationHandler;
import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEventConsumer;
import com.orion.core.util.ClassUtil;
import com.orion.infrastructure.persistence.jpa.entity.ReceivedEvent;
import com.orion.infrastructure.persistence.jpa.repository.ReceivedEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.OrderUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 集成事件处理器调用器
 *
 * <p>负责将集成事件分发到对应的处理器。
 * 实现 {@link IntegrationEventConsumer} 接口，供消息队列模块调用。
 *
 * <p>主要职责：
 * <ul>
 *   <li>幂等性检查（通过 ReceivedEventRepository）</li>
 *   <li>事件路由到对应的 IntegrationEventHandler</li>
 *   <li>按优先级顺序执行处理器</li>
 * </ul>
 */
@Slf4j
@RequiredArgsConstructor
@Component
public class IntegrationEventHandlerInvoker implements IntegrationEventConsumer {

    private final Map<Class<?>, List<IntegrationHandler<?>>> handlerCache = new ConcurrentHashMap<>();

    private final ReceivedEventRepository receivedEventRepository;

    /**
     * 注册集成事件处理器
     */
    public void registerHandler(IntegrationHandler<?> handler) {
        Class<?> eventType = ClassUtil.resolveGenericTypeClass(handler, 0, IntegrationHandler.class);
        if (eventType == null) {
            log.warn("集成事件处理器[{}]事件类型为空", handler.getClass().getSimpleName());
            return;
        }

        List<IntegrationHandler<?>> handlers = handlerCache.computeIfAbsent(eventType, k -> new ArrayList<>());
        handlers.add(handler);
        log.debug("注册集成事件处理器 handler: {} eventType: {}", handler.getClass().getSimpleName(), eventType.getSimpleName());
    }

    /**
     * 消费集成事件（实现 IntegrationEventConsumer 接口）
     *
     * <p>该方法由消息队列的监听器调用，内部委托给 {@link #handle(IntegrationEventData)} 方法。
     *
     * @param eventData 集成事件数据
     */
    @Override
    public void consume(IntegrationEventData<?> eventData) {
        handle(eventData);
    }

    /**
     * 处理单个集成事件
     *
     * <p>核心处理逻辑：
     * <ol>
     *   <li>幂等性检查：保存到 ReceivedEvent 表，避免重复消费</li>
     *   <li>查找对应的事件处理器</li>
     *   <li>按优先级顺序执行处理器</li>
     * </ol>
     *
     * @param eventData 集成事件数据
     */
    @SuppressWarnings("unchecked")
    @Transactional(rollbackFor = Exception.class)
    public void handle(IntegrationEventData<?> eventData) {
        if (eventData == null || eventData.getPayload() == null) {
            log.warn("Invalid integration event data: {}", eventData);
            return;
        }

        try {
            receivedEventRepository.save(new ReceivedEvent(eventData));
        } catch (DuplicateKeyException e) {
            log.error("写入集成事件消费记录，唯一索引冲突 eventId: {} type: {}", eventData.getEventId(), eventData.getPayload(), e);
            return;
        }

        Class<?> eventType = eventData.getPayload().getClass();
        List<IntegrationHandler<?>> handlers = handlerCache.get(eventType);

        if (handlers == null || handlers.isEmpty()) {
            return;
        }

        handlers.stream()
                .sorted(Comparator.comparingInt(h -> getOrder(h.getClass())))
                .forEach(handler -> {
                    try {
                        ((IntegrationHandler<IntegrationEvent>) handler).handle(eventData.getPayload());
                    } catch (Exception e) {
                        log.error("集成事件处理异常 Handler: {} EventId: {}", handler.getClass().getSimpleName(), eventData.getEventId(), e);
                    }
                });
    }

    private int getOrder(Class<?> handlerClass) {
        return OrderUtils.getOrder(handlerClass, Ordered.LOWEST_PRECEDENCE);
    }
}
