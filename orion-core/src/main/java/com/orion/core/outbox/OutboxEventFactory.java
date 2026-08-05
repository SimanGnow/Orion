package com.orion.core.outbox;

import com.orion.api.event.data.DomainEventEnvelope;

/**
 * Outbox事件工厂接口
 * 用于创建具体的Outbox事件实体
 */
public interface OutboxEventFactory {

    /**
     * 从事件数据创建Outbox事件实体
     */
    OutboxEventEntity createOutboxEvent(DomainEventEnvelope<?> eventData);
}
