package com.orion.event.core.domain;

import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventEnvelope;

/** 通过进程内 handler 链派发一条持久化的本地投递。 */
@FunctionalInterface
public interface EventDispatcher {

    void dispatch(EventProcessingMode mode, DomainEventEnvelope<?> event);

    /**
     * 返回只用于拓扑一致性比较的不透明 handler 注册面身份。
     *
     * <p>默认值表示注册面不可证明；共享 {@link EventHandlerRegistry} 的实现应覆盖此方法并返回该注册表身份。</p>
     */
    default Object handlerRegistryIdentity() {
        return this;
    }
}
