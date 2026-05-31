package com.orion.core.outbox;

/** @deprecated P1-3 迁移到 com.orion.outbox.core.port 包（orion-outbox-core 模块）。旧路径保留兼容，P1-9 删除。 */

import java.time.Instant;
import java.util.List;

/**
 * Outbox仓储接口
 * 用于解耦infrastructure层与具体持久化实现
 */
@Deprecated
public interface OutboxRepository<T extends OutboxEventEntity> {

    /**
     * 保存Outbox事件
     */
    T save(T event);

    /**
     * 批量保存Outbox事件
     */
    List<T> saveAll(Iterable<T> events);

    /**
     * 根据事件ID查找
     */
    T findByEventId(String eventId);

    /**
     * 查找指定状态且需要重试的事件
     */
    List<T> findByStateAndNextRetryAtBefore(OutboxEventEntity.EventState state, Instant time);

    /**
     * 查找所有指定状态的事件
     */
    List<T> findByState(OutboxEventEntity.EventState state);
}
