package com.orion.event.bus;

import com.orion.api.event.DomainEvent;

/**
 * Unified durable event publishing port.
 *
 * <p>P1-4：从 {@code orion-core} 抽出到 {@code orion-event-core}，仅依赖 {@code orion-api}。</p>
 */
public interface EventBus {

    void publish(DomainEvent event);
}
