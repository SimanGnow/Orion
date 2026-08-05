package com.orion.core.event.domain;

import com.orion.event.core.delivery.OutboxDeliveryKey;

import java.util.List;

/**
 * 事务提交事件发布端口。
 *
 * <p>GA-0b 解环引入：断开 {@code orion-outbox-jpa → orion-spring} 包依赖边。
 * {@link com.orion.outbox.jpa.event.process.DomainEventBatchProcessor} 原直接构造
 * {@code com.orion.spring.event.domain.DomainEventTransactionCommittedEvent} /
 * {@code com.orion.spring.event.integration.IntegrationEventTransactionCommittedEvent}
 * （Spring {@code ApplicationEvent} 子类）并经 {@code ApplicationEventPublisher} 发布，致使
 * {@code outbox} 切片依赖 {@code spring} 切片，与 {@code spring→core} / {@code core→outbox}
 * 构成 {@code core→outbox→spring→core} 包循环（跨任务通用遗留 #8）。
 *
 * <p>本端口把「事务内发布已提交事件数据」抽象为纯 Java 接口，{@code DomainEventBatchProcessor}
 * 仅依赖本端口；适配器 {@code DefaultTransactionCommittedEventPublisher}（orion-spring）实现本端口，
 * 内部仍构造原 Spring {@code ApplicationEvent} 子类并经 {@code ApplicationEventPublisher} 发布——
 * {@code EventPublisherListener} 的 {@code @TransactionalEventListener} 链路、AFTER_COMMIT 语义、
 * outbox 状态机推进全部不变。
 *
 * <p><b>端口选址理由</b>：端口只暴露领域事件投递键，不暴露持久化数据实现。具体 {@code DomainEventEnvelope}
 * 由 JPA 适配器负责重建，避免 {@code orion-event-core} / {@code orion-outbox-core} 依赖持久化模块；
 * {@code DomainEventBatchPublisher} 仍位于本包，是事务提交编排的落点。
 */
public interface TransactionCommittedEventPublisher {

    /**
     * 发布仅包含键的持久化投递信号，供 AFTER_COMMIT 阶段派发。
     *
     * <p>在任务 7 提供 Spring 事件适配器前，默认实现保持快速失败。保留默认方法可以兼容已有自定义实现，
     * 同时禁止回退到旧的事件类型路由。</p>
     */
    default void publishDeliveries(Object source, List<OutboxDeliveryKey> keys) {
        throw new UnsupportedOperationException("Key-only durable delivery publishing is not configured");
    }
}
