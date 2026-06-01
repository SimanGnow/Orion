package com.orion.event.bus;

import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventData;

/**
 * 领域事件总线端口——进程内按 {@link EventProcessingMode} 派发。
 *
 * <p>P1-4：从 {@code orion-core} 抽出到 {@code orion-event-core}，签名仅引用
 * {@code orion-api} 类型。旧 {@code com.orion.core.event.EventProcessingMode} 兼容重载
 * 下沉到 {@code orion-core} 的弃用 shim。</p>
 */
public interface DomainEventBus {

    void publish(EventProcessingMode mode, DomainEventData<?> events);
}
