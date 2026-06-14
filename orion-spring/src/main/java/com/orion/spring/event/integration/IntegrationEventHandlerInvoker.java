package com.orion.spring.event.integration;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.IntegrationHandler;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.core.kit.ClassKit;
import com.orion.event.core.integration.IntegrationEventConsumer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.OrderUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 集成事件处理器调用器
 *
 * <p>P1-9 Step 4B：同时实现新旧接口以保证 Spring 运行期注入兼容。
 * 旧 {@code core.event.integration.IntegrationEventConsumer extends event.core.integration.IntegrationEventConsumer}，
 * 两者方法签名一致；实现接口冗余但不可或缺——仅实现新接口时，旧类型 {@code @Autowired} 拿不到 bean。
 * 下一大版本删除旧接口时同步移除本 implements 子句。</p>
 */
@Slf4j
public class IntegrationEventHandlerInvoker implements IntegrationEventConsumer,
        com.orion.core.event.integration.IntegrationEventConsumer {

    private final Map<Class<?>, List<IntegrationHandler<?>>> handlerRepository = new ConcurrentHashMap<>();

    private final ReceivedEventRepository receivedEventRepository;

    /** 消费者标识（P2-7）：写入 received_event.consumer_id，构成「每 consumer 一次」的幂等键。 */
    private final String consumerId;

    public IntegrationEventHandlerInvoker(ReceivedEventRepository receivedEventRepository, String consumerId) {
        this.receivedEventRepository = receivedEventRepository;
        this.consumerId = (consumerId == null || consumerId.isBlank()) ? "__default__" : consumerId;
    }

    /**
     * @deprecated P2-7 起以带 {@code consumerId} 的构造为主入口；本构造按 {@code __default__} 消费者落库，兼容旧调用/测试。
     */
    @Deprecated
    public IntegrationEventHandlerInvoker(ReceivedEventRepository receivedEventRepository) {
        this(receivedEventRepository, "__default__");
    }

    /** 本调用器写入 received_event 的消费者标识（P2-7）。 */
    public String getConsumerId() {
        return consumerId;
    }

    /**
     * 注册集成事件处理器
     */
    public void registerHandler(IntegrationHandler<?> handler) {
        Class<?> eventType = ClassKit.resolveGenericTypeClass(handler, 0, IntegrationHandler.class);
        if (eventType == null) {
            log.warn("集成事件处理器[{}]事件类型为空", handler.getClass().getSimpleName());
            return;
        }

        List<IntegrationHandler<?>> handlers = handlerRepository.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>());
        handlers.add(handler);
        log.debug("注册集成事件处理器 handler: {} eventType: {}", handler.getClass().getSimpleName(), eventType.getSimpleName());
    }

    /**
     * 消费集成事件（实现 IntegrationEventConsumer 接口）
     *
     * @param eventData 集成事件数据
     */
    @Override
    @SuppressWarnings("unchecked")
    @Transactional(rollbackFor = Exception.class)
    public void consume(IntegrationEventData<?> eventData) {
        if (eventData == null || eventData.getPayload() == null) {
            log.warn("Invalid integration event data: {}", eventData);
            return;
        }

        // 幂等性检查：通过 ReceivedEventRepository 按 (consumerId, eventId) 保存事件记录
        try {
            receivedEventRepository.save(eventData, consumerId);
        } catch (DataIntegrityViolationException e) {
            // 复合唯一约束 (consumer_id, event_id) 冲突 → 该 consumer 已消费过，幂等跳过
            log.info("集成事件已被消费，幂等跳过 consumerId: {} eventId: {}", consumerId, eventData.getEventId());
            return;
        }

        // 查找并执行事件处理器
        Class<?> eventType = eventData.getPayload().getClass();
        List<IntegrationHandler<?>> handlers = handlerRepository.get(eventType);

        if (handlers == null || handlers.isEmpty()) {
            return;
        }

        handlers.stream()
                .sorted(Comparator.comparingInt(h -> getOrder(h.getClass())))
                .forEach(handler -> {
                    try {
                        // payload 类型为 api.IntegrationEvent；IntegrationHandler<E extends core.IntegrationEvent>
                        // 仍绑定到 core，故需显式 downcast（运行期实例必然是 core.IntegrationEvent，因为
                        // payload 来自 TopicRegistry/Deserializer 反序列化得到的 core.IntegrationEvent 子类实例）。
                        // P2+: IntegrationHandler 类型变量提升到 api.IntegrationEvent 后可去掉本 cast。
                        ((IntegrationHandler<IntegrationEvent>) handler).handle((IntegrationEvent) eventData.getPayload());
                    } catch (Exception e) {
                        log.error("集成事件处理异常 Handler: {} EventId: {}", handler.getClass().getSimpleName(), eventData.getEventId(), e);
                        throw e;
                    }
                });
    }

    private int getOrder(Class<?> handlerClass) {
        return OrderUtils.getOrder(handlerClass, Ordered.LOWEST_PRECEDENCE);
    }
}
