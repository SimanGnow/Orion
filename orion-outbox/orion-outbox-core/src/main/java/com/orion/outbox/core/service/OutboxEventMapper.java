package com.orion.outbox.core.service;

/**
 * Outbox 事件映射器接口
 * <p>
 * 定义将 Outbox 事件转换为事件数据的操作
 * </p>
 */
public interface OutboxEventMapper {

    /**
     * 将 Outbox 事件转换为事件数据对象
     *
     * @param event Outbox 事件对象（具体类型由实现类定义）
     * @return 事件数据对象（DomainEventData 或 IntegrationEventData）
     */
    Object mapToEventData(Object event);
}
