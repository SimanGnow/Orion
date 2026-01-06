package com.orion.core.event;

/**
 * 领域事件收集器接口
 *
 * <p>默认实现：{@code com.orion.infrastructure.event.DefaultDomainEventCollector}</p>
 *
 * @see com.orion.core.domain.AggregateRoot
 * @see com.orion.core.event.DomainEvent
 */
public interface DomainEventCollector {

    /**
     * 将事件添加到当前事务的事件桶，在事务提交前批量处理
     */
    void collectFrom(Object entity);
}
