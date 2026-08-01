package com.orion.spring.event;

import com.orion.core.event.data.GenericDomainEventData;
import com.orion.core.event.data.GenericIntegrationEventData;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;

/**
 * GA-0b 解环适配器：把 {@link TransactionCommittedEventPublisher} 端口桥接到 Spring
 * {@link ApplicationEventPublisher}。
 *
 * <p>原 {@code DomainEventBatchProcessor}（orion-outbox-jpa）直接构造旧 typed committed events
 * 并经 {@code ApplicationEventPublisher} 发布——致使 {@code outbox→spring} 包依赖边成环
 * （{@code core→outbox→spring→core}，跨任务通用遗留 #8）。GA-0b 把发布动作抽象为端口
 * （{@link TransactionCommittedEventPublisher}，orion-core），{@code DomainEventBatchProcessor}
 * 仅依赖端口；在 U2 中，本适配器只桥接 key-only {@link OutboxDeliveryTransactionCommittedEvent}。
 * 旧 typed 方法保留到 U5 仅为源码编译兼容，并在事务内立即失败，避免注册会在 AFTER_COMMIT 才失败的旧路径。
 *
 * <p>{@code source} 仍由调用方传入，保证 key-only event 的 {@code ApplicationEvent#getSource()} 为
 * 调用方实例。
 */
@RequiredArgsConstructor
public class DefaultTransactionCommittedEventPublisher implements TransactionCommittedEventPublisher {

    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public void publishDomainEvents(Object source, List<GenericDomainEventData<?>> events) {
        throw legacyCommittedEventPublishingDisabled();
    }

    @Override
    public void publishIntegrationEvents(Object source, List<GenericIntegrationEventData<?>> events) {
        throw legacyCommittedEventPublishingDisabled();
    }

    @Override
    public void publishDeliveries(Object source, List<OutboxDeliveryKey> keys) {
        applicationEventPublisher.publishEvent(new OutboxDeliveryTransactionCommittedEvent(source, keys));
    }

    private static UnsupportedOperationException legacyCommittedEventPublishingDisabled() {
        return new UnsupportedOperationException(
                "Legacy committed-event publishing is disabled in U2; publish durable delivery keys instead");
    }
}
