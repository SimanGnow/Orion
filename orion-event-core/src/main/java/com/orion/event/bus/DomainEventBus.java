package com.orion.event.bus;

import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventData;

/**
 * 领域事件总线端口——进程内按 {@link EventProcessingMode} 派发。
 *
 * <p>P1-4：从 {@code orion-core} 抽出到 {@code orion-event-core}，签名仅引用
 * {@code orion-api} 类型。SR-3a 已退役旧 core 兼容重载，本端口是唯一发布签名。</p>
 */
public interface DomainEventBus {

    void publish(EventProcessingMode mode, DomainEventData<?> events);
}
