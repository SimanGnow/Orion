package com.orion.infrastructure.event.bus;

import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.core.event.data.IntegrationEventData;
import lombok.extern.slf4j.Slf4j;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;

/**
 * 空操作的分布式事件总线实现
 * 当没有配置Redis时使用
 */
@Slf4j
public class NoOpIntegrationEventBus implements IntegrationEventBus {
    @Override
    public CompletableFuture<String> publish(IntegrationEventData<?> event) {
        log.debug("NoOp integration event bus: ignoring event {}", event.getEventId());
        return CompletableFuture.completedFuture(event.getEventId());
    }

    @Override
    public CompletableFuture<Void> publish(Collection<? extends IntegrationEventData<?>> events) {
        log.debug("NoOp integration event bus: ignoring {} events", events.size());
        return CompletableFuture.completedFuture(null);
    }
}