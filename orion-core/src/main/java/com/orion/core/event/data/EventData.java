package com.orion.core.event.data;

import com.orion.core.event.Event;

/**
 * @deprecated 迁移到 {@link com.orion.api.event.data.EventData}（P1-4）。
 *             旧路径保留兼容，P1-9 删除。
 */
@Deprecated
public interface EventData<T extends Event> extends com.orion.api.event.data.EventData<T> {
}
