package com.orion.api.event.data;

import com.orion.api.event.IntegrationEvent;

/**
 * 集成事件数据包装契约。
 *
 * @param <T> 集成事件类型
 */
public interface IntegrationEventData<T extends IntegrationEvent> extends EventData<T> {

    /** 主题/队列名称 */
    String getTopic();

    /** 事件具体类型（用于反序列化与派发） */
    Class<T> getType();
}
