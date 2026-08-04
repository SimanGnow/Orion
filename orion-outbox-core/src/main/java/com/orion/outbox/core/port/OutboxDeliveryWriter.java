package com.orion.outbox.core.port;

import com.orion.event.core.delivery.OutboxDelivery;

import java.util.List;

/**
 * 在调用方现有事务中追加不可变 Outbox 投递快照。
 *
 * <p>一批快照的身份是 {@code (eventId, channel)}：同一事件可以同时拥有 LOCAL 与 DISTRIBUTED
 * 两个投递行，但同一通道不得重复。</p>
 */
@FunctionalInterface
public interface OutboxDeliveryWriter {

    void appendAll(List<OutboxDelivery> deliveries);
}
