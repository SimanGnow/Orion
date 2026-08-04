package com.orion.outbox.core.service;

import com.orion.event.core.delivery.OutboxDelivery;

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

    /**
     * 将持久化行恢复为中性投递快照。
     *
     * <p>默认实现保留既有 mapper SPI 的二进制/源码兼容；U2 的 snapshot reader 只接受显式实现此能力的
     * mapper，缺席时必须 fail-loud，不能退回运行时路由重算。</p>
     *
     * @param event Outbox 事件对象（具体类型由实现类定义）
     * @return 携带持久化路由字段的投递快照
     */
    default OutboxDelivery mapToDelivery(Object event) {
        throw new UnsupportedOperationException("Outbox delivery snapshot mapping is not supported");
    }
}
