package com.orion.core.event.data;

import com.orion.core.event.DomainEvent;

/**
 * @deprecated 迁移到 {@link com.orion.api.event.data.DomainEventData}（P1-4）。
 *             旧路径保留兼容；dual-extends 同时继承 {@link EventData} 以保留旧类型层级
 *             （{@code DomainEventData <: EventData}），P1-9 删除。
 */
@Deprecated
public interface DomainEventData<T extends DomainEvent>
        extends com.orion.api.event.data.DomainEventData<T>, EventData<T> {
}
