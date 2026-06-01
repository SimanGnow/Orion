package com.orion.api.event.data;

import com.orion.api.event.DomainEvent;

/**
 * 领域事件数据包装契约。
 *
 * @param <T> 领域事件类型
 */
public interface DomainEventData<T extends DomainEvent> extends EventData<T> {

    /** 事件所属聚合根 ID（用于分片与顺序） */
    String getArId();
}
