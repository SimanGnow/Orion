package com.orion.spring.event;

import com.orion.core.event.data.GenericDomainEventData;
import com.orion.core.event.data.GenericIntegrationEventData;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.spring.event.domain.DomainEventTransactionCommittedEvent;
import com.orion.spring.event.integration.IntegrationEventTransactionCommittedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;

/**
 * GA-0b 解环适配器：把 {@link TransactionCommittedEventPublisher} 端口桥接到 Spring
 * {@link ApplicationEventPublisher}。
 *
 * <p>原 {@code DomainEventBatchProcessor}（orion-outbox-jpa）直接构造
 * {@link DomainEventTransactionCommittedEvent} / {@link IntegrationEventTransactionCommittedEvent}
 * 并经 {@code ApplicationEventPublisher} 发布——致使 {@code outbox→spring} 包依赖边成环
 * （{@code core→outbox→spring→core}，跨任务通用遗留 #8）。GA-0b 把发布动作抽象为端口
 * （{@link TransactionCommittedEventPublisher}，orion-core），{@code DomainEventBatchProcessor}
 * 仅依赖端口；本适配器在 orion-spring 实现端口，内部仍构造原 Spring {@code ApplicationEvent}
 * 子类——{@link EventPublisherListener} 的 {@code @TransactionalEventListener} 链路完全不变。
 *
 * <p><b>运行期行为不变</b>：事件类型 / payload / {@code source} / 发布时机（事务内）/ 监听阶段（AFTER_COMMIT）
 * 全部与解环前等价。{@code source} 由调用方（{@code DomainEventBatchProcessor}）传入，保证
 * {@code ApplicationEvent#getSource()} 仍为 processor 实例——外部自定义 listener 读取 {@code source}
 * 时行为不变。GA-0b review followup [P1]。
 */
@RequiredArgsConstructor
public class DefaultTransactionCommittedEventPublisher implements TransactionCommittedEventPublisher {

    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public void publishDomainEvents(Object source, List<GenericDomainEventData<?>> events) {
        applicationEventPublisher.publishEvent(new DomainEventTransactionCommittedEvent(source, events));
    }

    @Override
    public void publishIntegrationEvents(Object source, List<GenericIntegrationEventData<?>> events) {
        applicationEventPublisher.publishEvent(new IntegrationEventTransactionCommittedEvent(source, events));
    }

    @Override
    public void publishDeliveries(Object source, List<OutboxDeliveryKey> keys) {
        applicationEventPublisher.publishEvent(new OutboxDeliveryTransactionCommittedEvent(source, keys));
    }
}
