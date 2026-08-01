package com.orion.core.event.domain;

import com.orion.core.event.data.GenericDomainEventData;
import com.orion.core.event.data.GenericIntegrationEventData;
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
 * <p><b>端口选址理由</b>：payload 类型 {@link GenericDomainEventData} / {@link GenericIntegrationEventData}
 * 位于 {@code com.orion.core.event.data}（orion-core 模块）。{@code orion-event-core} /
 * {@code orion-outbox-core} 的 enforcer 白名单禁止 {@code com.orion.core..}，无法承载引用这些 payload
 * 的端口；orion-core 持有 payload 类型且无 enforcer 限制，{@code DomainEventBatchPublisher} 已在此包，
 * 是唯一可行落点。
 */
public interface TransactionCommittedEventPublisher {

    /**
     * 在活动事务内发布领域事件数据（触发 {@code @TransactionalEventListener} AFTER_COMMIT）。
     *
     * @param source  Spring {@code ApplicationEvent} 的 {@code source}——由调用方传入，
     *                保证 {@code ApplicationEvent#getSource()} 与解环前等价（原由
     *                {@code DomainEventBatchProcessor} 内构造，{@code source=this}）。
     *                GA-0b review followup [P1]：避免 {@code source} 静默变为适配器实例，
     *                外部自定义 listener 读取 {@code source} 时行为不变。
     * @param events  已转换的领域事件数据列表
     */
    void publishDomainEvents(Object source, List<GenericDomainEventData<?>> events);

    /**
     * 在活动事务内发布集成事件数据（触发 {@code @TransactionalEventListener} AFTER_COMMIT）。
     *
     * @param source  Spring {@code ApplicationEvent} 的 {@code source}（语义同 {@link #publishDomainEvents}）
     * @param events  已转换的集成事件数据列表
     */
    void publishIntegrationEvents(Object source, List<GenericIntegrationEventData<?>> events);

    /**
     * Publishes a key-only durable delivery signal for AFTER_COMMIT dispatch.
     *
     * <p>The default remains fail-loud until Task 7 supplies the Spring event adapter. Keeping it default preserves
     * existing custom implementations while forbidding a fallback to legacy event-kind routing.</p>
     */
    default void publishDeliveries(Object source, List<OutboxDeliveryKey> keys) {
        throw new UnsupportedOperationException("Key-only durable delivery publishing is not configured");
    }
}
