package com.orion.event.core.delivery;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;

/**
 * 一条待持久化/投递的不可变路由快照。
 *
 * <p>U1 仅建立数据边界，尚不生成或消费该快照。路由元数据由后续 planner 在计划期一次性确定；
 * {@code partitionKey} 的持久化来源复用 Outbox {@code stream_id}。</p>
 *
 * @param eventData         事件 envelope
 * @param channel           实际投递通道
 * @param transportTarget   分布式传输适配器标识，本地通道可为空
 * @param topic             分布式目标主题，本地通道可为空
 * @param partitionKey      分区键
 * @param eventType         线上的逻辑事件类型
 * @param schemaVersion     schema 版本
 * @param originConsumerId  LOCAL_FIRST 诊断来源，其他通道可为空
 */
public record OutboxDelivery(
        DomainEventEnvelope<? extends DomainEvent> eventData,
        Channel channel,
        String transportTarget,
        String topic,
        String partitionKey,
        String eventType,
        int schemaVersion,
        String originConsumerId) {
}
