package com.orion.event.bus;

import com.orion.api.event.DomainEvent;

/**
 * 事件总线顶层端口——分流领域事件与集成事件两条通道。
 *
 * <p>P1-4：从 {@code orion-core} 抽出到 {@code orion-event-core}，仅依赖 {@code orion-api}。</p>
 */
public interface EventBus {

    DomainEventBus domain();

    IntegrationEventBus integration();

    /**
     * Adds one domain event to the caller transaction's durable Outbox plan.
     *
     * <p>Legacy implementations remain source-compatible during the U2 wiring window but must fail loudly instead
     * of silently falling back to immediate delivery.</p>
     */
    default void publish(DomainEvent event) {
        throw new IllegalStateException("Durable event publishing is not configured");
    }
}
