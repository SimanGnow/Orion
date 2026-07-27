package com.orion.core.event.data;

import com.orion.api.event.Event;

/**
 * @deprecated 迁移到 {@link com.orion.api.event.data.EventData}（P1-4）。
 *             此包装类型在 2.x 作为红线兼容契约保留，SR-3a 不删除。
 */
@Deprecated
public interface EventData<T extends Event> extends com.orion.api.event.data.EventData<T> {
}
