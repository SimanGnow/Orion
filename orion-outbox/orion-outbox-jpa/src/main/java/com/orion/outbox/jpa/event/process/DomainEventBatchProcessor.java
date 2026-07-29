package com.orion.outbox.jpa.event.process;

import com.orion.core.event.DomainEvent;
import com.orion.core.outbox.OutboxEventFactory;
import com.orion.core.event.data.GenericDomainEventData;
import com.orion.core.event.domain.DomainEventBatchPublisher;
import com.orion.core.event.domain.DomainEventEnvelope;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 领域事件批处理器
 *
 * <p>统一处理领域事件的 Outbox 持久化和事务事件发布。
 * 将原本分散在基础仓储实现中的事件处理逻辑抽离，实现职责分离和代码复用。</p>
 *
 * <p>核心方法：</p>
 * <ul>
 *   <li>{@link #persistAndPublish(List)} - 在事务内持久化事件到 Outbox 并发布事件</li>
 * </ul>
 *
 * <p>关键设计：</p>
 * <ul>
 *   <li>事件发布必须在事务内完成，以便 @TransactionalEventListener 能够正确触发</li>
 * </ul>
 */
@Slf4j
public class DomainEventBatchProcessor implements DomainEventBatchPublisher {

    private final OutboxEventRepository outboxRepository;
    private final OutboxEventFactory outboxEventFactory;
    private final TransactionCommittedEventPublisher transactionCommittedEventPublisher;

    public DomainEventBatchProcessor(
            OutboxEventRepository outboxRepository,
            OutboxEventFactory outboxEventFactory,
            TransactionCommittedEventPublisher transactionCommittedEventPublisher) {
        this.outboxRepository = outboxRepository;
        this.outboxEventFactory = outboxEventFactory;
        this.transactionCommittedEventPublisher = transactionCommittedEventPublisher;
    }

    /**
     * 持久化事件到 Outbox 并在事务内发布（在事务内执行）
     *
     * <p>关键：必须在事务内发布事件，以便 @TransactionalEventListener 能够正确触发。
     * 事件发布后，EventPublisherListener 会在 AFTER_COMMIT 阶段处理事件。</p>
     *
     * @param envelopes 事件包裹列表
     */
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public void persistAndPublish(List<DomainEventEnvelope> envelopes) {
        if (CollectionUtils.isEmpty(envelopes)) {
            return;
        }

        List<DomainEvent> events = envelopes.stream()
                .flatMap(envelope -> envelope.events().stream())
                .toList();

        if (events.isEmpty()) {
            return;
        }

        log.debug("Persisting and publishing {} events from {} envelopes", events.size(), envelopes.size());

        EventProcessingResult result = EventProcessingResult.fromEvents(events, outboxEventFactory);

        // 保存到 Outbox
        if (!result.outboxEvents().isEmpty()) {
            outboxRepository.saveAll(result.outboxEvents());
            log.debug("Saved {} outbox events", result.outboxEvents().size());
        }

        // 在事务内发布事件，确保 @TransactionalEventListener 能够触发
        publishInTransaction(result.domainEvents());
    }

    /**
     * 在事务内发布事件
     *
     * <p>此方法必须在活动事务内调用，以便 @TransactionalEventListener 能够正确注册和触发。</p>
     *
     * <p>GA-0b：发布动作经 {@link TransactionCommittedEventPublisher} 端口委托给 orion-spring 适配器
     * （{@code DefaultTransactionCommittedEventPublisher}），断开本模块对 orion-spring 的编译依赖
     * （解 {@code core→outbox→spring→core} 包循环）。事件类型 / payload / 发布时机不变。</p>
     */
    private void publishInTransaction(List<GenericDomainEventData<?>> domainEvents) {
        if (!domainEvents.isEmpty()) {
            transactionCommittedEventPublisher.publishDomainEvents(this, domainEvents);
            log.trace("Published {} domain events in transaction", domainEvents.size());
        }
    }

    /**
     * 事件处理结果记录类
     * 封装领域事件和 Outbox 事件的处理结果
     */
    private record EventProcessingResult(
            List<GenericDomainEventData<?>> domainEvents,
            List<OutboxEvent> outboxEvents
    ) {
        /**
         * 从领域事件列表创建处理结果
         *
         * @param events 领域事件列表
         * @param outboxEventFactory Outbox事件工厂
         * @return 事件处理结果
         */
        static EventProcessingResult fromEvents(
                List<DomainEvent> events,
                OutboxEventFactory outboxEventFactory) {

            List<GenericDomainEventData<?>> domainEvents = new ArrayList<>();
            List<OutboxEvent> outboxEvents = new ArrayList<>();

            for (DomainEvent event : events) {
                // 1. 处理领域事件
                GenericDomainEventData<?> domainEventData = GenericDomainEventData.fromEvent(event);
                domainEvents.add(domainEventData);
                outboxEvents.add((OutboxEvent) outboxEventFactory.createOutboxEvent(domainEventData));
            }

            return new EventProcessingResult(domainEvents, outboxEvents);
        }
    }
}
