package com.orion.spring.event.integration;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.IntegrationHandler;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.core.kit.ClassKit;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventDataHandler;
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

    /**
     * C3a：envelope-aware handler 注册表（按事件类型）。
     * 与 {@link #handlerRepository}（payload-only {@link IntegrationHandler}）并行；
     * {@link #consume(IntegrationEventData)} 内先执行 payload-only handler，再执行 envelope-aware handler。
     * envelope-aware handler 接收完整 {@link IntegrationEventData}（含 broker 位点，若为
     * {@link com.orion.event.core.integration.PositionedIntegrationEventData}），在 invoker
     * {@code @Transactional} 幂等事务内执行。
     * <b>同一 JPA 资源路径</b>：received_event + JPA 读模型 + checkpoint 同事务闭合（C3a）；
     * <b>Mongo 等异构写</b>：不参与本事务，最终一致 + 幂等 upsert（C3b）。
     */
    private final Map<Class<?>, List<IntegrationEventDataHandler<?>>> envelopeHandlerRepository = new ConcurrentHashMap<>();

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
     * C3a：注册 envelope-aware 集成事件处理器（接收完整 {@link IntegrationEventData}，含 broker 位点）。
     *
     * <p>由 {@link #consume(IntegrationEventData)} 在同一幂等 JPA 事务内调用（received_event save 之后）。
     * 异常传播 → JPA 事务回滚：received_event +（若读模型/checkpoint 同属该 JPA 资源）一并回滚。
     * handler 内 Mongo 等异构写不在本事务内，见 {@link IntegrationEventDataHandler} 事务边界。</p>
     *
     * @param eventType 事件类型（显式指定，避免泛型解析不确定）
     * @param handler   envelope-aware handler
     */
    @SuppressWarnings("unchecked")
    public <E extends IntegrationEvent> void registerEventDataHandler(
            Class<E> eventType, IntegrationEventDataHandler<E> handler) {
        envelopeHandlerRepository.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>())
                .add((IntegrationEventDataHandler<?>) handler);
        log.debug("注册 envelope-aware 处理器: {} eventType: {}", handler.getClass().getSimpleName(), eventType.getSimpleName());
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

        // 2.1-K6 D2：exists() 预检（已提交重复的 fast-path）。持久化键 = payload.getId()（ReceivedEvent L58），
        // 非 envelope eventId（二者可独立，mismatch 时用 eventData.getEventId() 预检会失效）。预检命中已提交行
        // -> 直接返回，事务内无 INSERT -> 干净提交 -> ACK。无预检时 IDENTITY INSERT 冲突标记事务 rollback-only，
        // catch-and-return 提交抛 UnexpectedRollbackException（ReceivedEventIdempotencyTransactionIT 实证）。
        // 并发仲裁仍由 uk_received_consumer_event 唯一约束承担（exists 未命中的并发 race 见下 catch）。
        if (receivedEventRepository.exists(consumerId, eventData.getPayload().getId())) {
            log.info("集成事件已被消费，幂等跳过（exists 预检）consumerId: {} eventId: {}",
                    consumerId, eventData.getPayload().getId());
            return;
        }

        // 幂等性检查：通过 ReceivedEventRepository 按 (consumerId, eventId) 保存事件记录
        try {
            receivedEventRepository.save(eventData, consumerId);
        } catch (DataIntegrityViolationException e) {
            // 并发 race（exists 预检未命中但 INSERT 冲突，rare）-> 幂等跳过。冲突 INSERT 已标记事务
            // rollback-only，catch-and-return 提交仍抛 UnexpectedRollbackException（listener 重投 -> exists 命中 ACK）。
            log.info("集成事件已被消费，幂等跳过（唯一约束冲突）consumerId: {} eventId: {}",
                    consumerId, eventData.getPayload().getId());
            return;
        }

        // 查找并执行事件处理器
        Class<?> eventType = eventData.getPayload().getClass();
        List<IntegrationHandler<?>> handlers = handlerRepository.get(eventType);
        List<IntegrationEventDataHandler<?>> envelopeHandlers = envelopeHandlerRepository.get(eventType);

        boolean hasPayloadHandlers = handlers != null && !handlers.isEmpty();
        boolean hasEnvelopeHandlers = envelopeHandlers != null && !envelopeHandlers.isEmpty();
        if (!hasPayloadHandlers && !hasEnvelopeHandlers) {
            return;
        }

        // 1. payload-only handler（向后兼容，既有 IntegrationHandler）
        if (hasPayloadHandlers) {
            handlers.stream()
                    .sorted(Comparator.comparingInt(h -> getOrder(h.getClass())))
                    .forEach(handler -> {
                        try {
                            ((IntegrationHandler<IntegrationEvent>) handler).handle((IntegrationEvent) eventData.getPayload());
                        } catch (Exception e) {
                            log.error("集成事件处理异常 Handler: {} EventId: {}", handler.getClass().getSimpleName(), eventData.getEventId(), e);
                            throw e;
                        }
                    });
        }

        // 2. C3a: envelope-aware handler（接收完整 IntegrationEventData，含 broker 位点）
        // JPA 路径：异常传播 → @Transactional 回滚 received_event + 同资源读模型/checkpoint；
        // Mongo 等异构写不在本事务内（最终一致，见 IntegrationEventDataHandler / ProjectionIntegrationEventDataHandler）
        if (hasEnvelopeHandlers) {
            envelopeHandlers.stream()
                    .sorted(Comparator.comparingInt(h -> getOrder(h.getClass())))
                    .forEach(handler -> {
                        try {
                            @SuppressWarnings("rawtypes")
                            IntegrationEventData rawEventData = eventData;
                            ((IntegrationEventDataHandler<IntegrationEvent>) handler).handle(rawEventData);
                        } catch (Exception e) {
                            log.error("envelope-aware 处理异常 Handler: {} EventId: {}", handler.getClass().getSimpleName(), eventData.getEventId(), e);
                            throw e;  // 传播 → JPA 事务回滚（异构写边界见 handler 契约）
                        }
                    });
        }
    }

    private int getOrder(Class<?> handlerClass) {
        return OrderUtils.getOrder(handlerClass, Ordered.LOWEST_PRECEDENCE);
    }
}
