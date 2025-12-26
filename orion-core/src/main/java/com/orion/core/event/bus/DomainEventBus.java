package com.orion.core.event.bus;

import com.orion.core.event.EventProcessingMode;
import com.orion.core.event.data.DomainEventData;

import java.util.Arrays;
import java.util.Collection;

public interface DomainEventBus {

    void publish(EventProcessingMode mode, DomainEventData<?> events);
}
