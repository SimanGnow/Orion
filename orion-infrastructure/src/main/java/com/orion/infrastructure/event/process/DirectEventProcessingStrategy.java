package com.orion.infrastructure.event.process;

import com.orion.core.event.EventProcessingStrategy;
import com.orion.core.event.data.EventData;
import jakarta.annotation.Nonnull;

import java.util.List;
import java.util.function.Consumer;

public enum DirectEventProcessingStrategy implements EventProcessingStrategy {
    INSTANCE;

    @Override
    public void handle(@Nonnull List<? extends EventData<?>> events,
                       @Nonnull Consumer<List<? extends EventData<?>>> processor) {
        processor.accept(events);
    }
}
