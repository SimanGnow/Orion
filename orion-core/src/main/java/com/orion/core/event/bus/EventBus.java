package com.orion.core.event.bus;

/**
 * @deprecated 迁移到 {@link com.orion.event.bus.EventBus}（P1-4）。旧路径保留兼容，P1-9 删除。
 */
@Deprecated
public interface EventBus extends com.orion.event.bus.EventBus {

    /** 协变返回窄化到旧 shim，使旧调用方 {@code domain()} 仍可拿到带旧 enum 兼容重载的总线。 */
    @Override
    DomainEventBus domain();

    @Override
    IntegrationEventBus integration();
}
