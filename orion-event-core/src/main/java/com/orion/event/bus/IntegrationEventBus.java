package com.orion.event.bus;

import com.orion.api.event.data.IntegrationEventData;

import java.util.concurrent.CompletableFuture;

/**
 * 集成事件总线端口——跨进程发布（Outbox + Redis Stream）。
 *
 * <p>P1-4：从 {@code orion-core} 抽出到 {@code orion-event-core}，签名仅引用
 * {@code orion-api} 类型。</p>
 */
public interface IntegrationEventBus {

    CompletableFuture<String> publish(IntegrationEventData<?> event);
}
