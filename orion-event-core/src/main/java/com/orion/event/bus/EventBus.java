package com.orion.event.bus;

/**
 * 事件总线顶层端口——分流领域事件与集成事件两条通道。
 *
 * <p>P1-4：从 {@code orion-core} 抽出到 {@code orion-event-core}，仅依赖 {@code orion-api}。</p>
 */
public interface EventBus {

    DomainEventBus domain();

    IntegrationEventBus integration();
}
