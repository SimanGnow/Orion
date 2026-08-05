package com.orion.event.core.delivery;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;

import java.util.List;

/**
 * 把一个领域事件声明规划为实际 Outbox 投递快照的纯 Java 端口。
 *
 * <p>U1 不提供默认实现或运行时装配。</p>
 */
@FunctionalInterface
public interface DeliveryPlanner {

    List<OutboxDelivery> plan(DomainEventEnvelope<? extends DomainEvent> event);
}
