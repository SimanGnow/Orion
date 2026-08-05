package com.orion.api.event.data;

import com.orion.api.event.DomainEvent;

import java.time.Instant;

/**
 * 领域事件封装契约，承载 payload 及其事件元数据。
 *
 * @param <T> 被包装的领域事件类型
 */
public interface DomainEventEnvelope<T extends DomainEvent> {

    String getEventId();

    T getPayload();

    Instant getTimestamp();

    /** 事件所属聚合根 ID，也是发送侧的分区键来源。 */
    String getArId();
}
