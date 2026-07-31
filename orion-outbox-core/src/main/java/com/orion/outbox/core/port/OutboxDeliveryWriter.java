package com.orion.outbox.core.port;

import com.orion.event.core.delivery.OutboxDelivery;

import java.util.List;

/**
 * 在调用方现有事务中追加不可变 Outbox 投递快照。
 */
@FunctionalInterface
public interface OutboxDeliveryWriter {

    void appendAll(List<OutboxDelivery> deliveries);
}
