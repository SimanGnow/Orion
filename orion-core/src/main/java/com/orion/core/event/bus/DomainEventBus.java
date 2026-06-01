package com.orion.core.event.bus;

import com.orion.api.event.EventProcessingMode;
import com.orion.core.event.data.DomainEventData;

import java.util.Arrays;
import java.util.Collection;

public interface DomainEventBus {

    void publish(EventProcessingMode mode, DomainEventData<?> events);

    /**
     * 兼容期重载：接受旧 {@code com.orion.core.event.EventProcessingMode}，
     * 内部按 {@code name()} 映射到新 {@link EventProcessingMode}。
     *
     * @deprecated 改用 {@link #publish(EventProcessingMode, DomainEventData)}。
     *             P1-9 删除此重载。
     */
    @Deprecated
    @SuppressWarnings("deprecation")
    default void publish(com.orion.core.event.EventProcessingMode oldMode, DomainEventData<?> events) {
        EventProcessingMode mode = oldMode == null ? EventProcessingMode.AUTO : EventProcessingMode.valueOf(oldMode.name());
        publish(mode, events);
    }
}
