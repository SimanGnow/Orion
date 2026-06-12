package com.orion.core.event;

/**
 * @deprecated 迁移到 {@link com.orion.event.core.domain.DomainEventHandler}（P2-3）。
 * 旧路径保留兼容，下一大版本删除。
 */
@Deprecated
public interface DomainEventHandler<E extends DomainEvent>
        extends com.orion.event.core.domain.DomainEventHandler<E> {
}
