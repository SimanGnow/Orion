package com.orion.core.event.data;

import com.orion.core.event.integration.IntegrationEvent;

/**
 * @deprecated 迁移到 {@link com.orion.api.event.data.IntegrationEventData}（P1-4）。
 *             此红线包装类型继续继承 {@link EventData} 以保留既有类型层级
 *             （{@code IntegrationEventData <: EventData}）；SR-3a 不删除。
 */
@Deprecated
public interface IntegrationEventData<T extends IntegrationEvent>
        extends com.orion.api.event.data.IntegrationEventData<T>, EventData<T> {
}
