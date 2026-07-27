package com.orion.core.event.process;

import com.orion.api.event.data.EventData;
import com.orion.event.core.EventProcessingStrategy;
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
