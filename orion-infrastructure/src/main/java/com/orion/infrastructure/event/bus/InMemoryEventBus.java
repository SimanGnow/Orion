package com.orion.infrastructure.event.bus;

import com.orion.api.event.EventProcessingMode;
import com.orion.event.core.EventProcessingStrategy;
import com.orion.core.event.domain.EventHandlerInvoker;

import java.util.EnumMap;

/**
 * @deprecated 已迁至 {@link com.orion.eventbus.inmemory.InMemoryEventBus}（P1-6）。本类为兼容旧 import 的
 * {@code @Deprecated} 转发壳，请更新 import 到 {@code com.orion.eventbus.inmemory}。
 */
@Deprecated
public class InMemoryEventBus extends com.orion.eventbus.inmemory.InMemoryEventBus {

    public InMemoryEventBus(EventHandlerInvoker eventHandlerInvoker,
                            EnumMap<EventProcessingMode, EventProcessingStrategy> strategyMap) {
        super(eventHandlerInvoker, strategyMap);
    }
}
