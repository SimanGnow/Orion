package com.orion.event.bus;

import com.orion.api.event.DomainEvent;

/**
 * 统一的持久化事件发布端口。
 *
 * <p>P1-4：从 {@code orion-core} 抽出到 {@code orion-event-core}，仅依赖 {@code orion-api}。</p>
 */
@Deprecated(forRemoval = true)
public interface EventBus {

    void publish(DomainEvent event);
}
