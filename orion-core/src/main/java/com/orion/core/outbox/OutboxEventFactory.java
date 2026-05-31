package com.orion.core.outbox;

/** @deprecated P1-3 迁移到 com.orion.outbox.core.port 包（orion-outbox-core 模块）。旧路径保留兼容，P1-9 删除。 */

import com.orion.core.event.data.EventData;

/**
 * Outbox事件工厂接口
 * 用于创建具体的Outbox事件实体
 */
@Deprecated
public interface OutboxEventFactory {

    /**
     * 从事件数据创建Outbox事件实体
     */
    OutboxEventEntity createOutboxEvent(EventData<?> eventData);
}
