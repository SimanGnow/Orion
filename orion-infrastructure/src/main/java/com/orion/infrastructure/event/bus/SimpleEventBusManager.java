package com.orion.infrastructure.event.bus;

import com.orion.core.event.bus.DomainEventBus;
import com.orion.core.event.bus.IntegrationEventBus;

/**
 * @deprecated 已迁至 {@link com.orion.eventbus.inmemory.SimpleEventBusManager}（P1-6）。本类为兼容旧
 * import 的 {@code @Deprecated} 转发壳，请更新 import 到 {@code com.orion.eventbus.inmemory}。
 */
@Deprecated
public class SimpleEventBusManager extends com.orion.eventbus.inmemory.SimpleEventBusManager {

    public SimpleEventBusManager(DomainEventBus domainEventBus, IntegrationEventBus integrationEventBus) {
        super(domainEventBus, integrationEventBus);
    }
}
