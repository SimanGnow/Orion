package com.orion.api.event.data;

import com.orion.api.event.DomainEvent;

import java.time.Instant;

/**
 * 事件数据包装契约——承载事件 payload 及其传输元数据。
 *
 * @param <T> 被包装的事件类型
 */
public interface EventData<T extends DomainEvent> {

    String getEventId();

    T getPayload();

    Instant getTimestamp();

    /** 事件所属聚合根 ID，也是发送侧的分区键来源。 */
    String getArId();
}
