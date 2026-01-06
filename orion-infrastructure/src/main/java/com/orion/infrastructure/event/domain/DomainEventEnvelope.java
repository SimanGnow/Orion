package com.orion.infrastructure.event.domain;

import com.orion.core.domain.EntityId;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.DomainEventCollector;

import java.util.List;

/**
 * 领域事件包裹，用于记录事件与聚合标识
 *
 * <p>封装了聚合类型、聚合ID和事件列表，便于在事件处理流程中追踪事件来源。
 * 主要用于 {@link DomainEventCollector}
 * 收集聚合根产生的事件。</p>
 *
 * @param aggregateType 聚合根类型
 * @param aggregateId 聚合根ID
 * @param events 领域事件列表
 */
public record DomainEventEnvelope(
        Class<?> aggregateType,
        EntityId aggregateId,
        List<DomainEvent> events
) {
}
