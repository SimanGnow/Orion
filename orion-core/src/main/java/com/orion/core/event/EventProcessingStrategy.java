package com.orion.core.event;

import com.orion.core.event.data.EventData;

import java.util.List;
import java.util.function.Consumer;

public interface EventProcessingStrategy {
    void handle(List<? extends EventData<?>> events, Consumer<List<? extends EventData<?>>> processorChain);
}