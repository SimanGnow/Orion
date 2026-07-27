package com.orion.core.event.data;

import com.orion.core.event.DomainEvent;

/**
 * @deprecated 迁移到 {@link com.orion.api.event.data.DomainEventData}（P1-4）。
 *             此红线包装类型继续继承 {@link EventData} 以保留既有类型层级
 *             （{@code DomainEventData <: EventData}）；SR-3a 不删除。
 */
@Deprecated
public interface DomainEventData<T extends DomainEvent>
        extends com.orion.api.event.data.DomainEventData<T>, EventData<T> {
}
