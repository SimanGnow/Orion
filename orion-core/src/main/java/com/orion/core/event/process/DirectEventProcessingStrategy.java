package com.orion.core.event.process;

import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.EventProcessingStrategy;
import jakarta.annotation.Nonnull;

import java.util.List;
import java.util.function.Consumer;

public enum DirectEventProcessingStrategy implements EventProcessingStrategy {
    INSTANCE;

    @Override
    public void handle(@Nonnull List<? extends DomainEventEnvelope<?>> events,
                       @Nonnull Consumer<List<? extends DomainEventEnvelope<?>>> processor) {
        processor.accept(events);
    }
}
