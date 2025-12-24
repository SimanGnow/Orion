package com.orion.core.event.bus;

import com.orion.core.event.data.IntegrationEventData;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;

public interface IntegrationEventBus {
    CompletableFuture<String> publish(IntegrationEventData<?> event);

    CompletableFuture<Void> publish(Collection<? extends IntegrationEventData<?>> events);
}
