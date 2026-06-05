package com.orion.infrastructure.event.bus;

/**
 * @deprecated 已迁至 {@link com.orion.eventbus.inmemory.NoOpIntegrationEventBus}（P1-6）。本类为兼容旧
 * import 的 {@code @Deprecated} 转发壳，请更新 import 到 {@code com.orion.eventbus.inmemory}。
 */
@Deprecated
public class NoOpIntegrationEventBus extends com.orion.eventbus.inmemory.NoOpIntegrationEventBus {
}
