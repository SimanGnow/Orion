package com.orion.outbox.core.port;
import com.orion.core.event.data.EventData;

/**
 * Outbox事件工厂接口
 * 用于创建具体的Outbox事件实体
 */
public interface OutboxEventFactory {

    /**
     * 从事件数据创建Outbox事件实体
     */
    OutboxEventEntity createOutboxEvent(EventData<?> eventData);
}
