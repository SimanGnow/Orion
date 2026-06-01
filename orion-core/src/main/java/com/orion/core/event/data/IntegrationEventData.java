package com.orion.core.event.data;

import com.orion.core.event.integration.IntegrationEvent;

/**
 * @deprecated 迁移到 {@link com.orion.api.event.data.IntegrationEventData}（P1-4）。
 *             旧路径保留兼容；dual-extends 同时继承 {@link EventData} 以保留旧类型层级
 *             （{@code IntegrationEventData <: EventData}），P1-9 删除。
 */
@Deprecated
public interface IntegrationEventData<T extends IntegrationEvent>
        extends com.orion.api.event.data.IntegrationEventData<T>, EventData<T> {
}
