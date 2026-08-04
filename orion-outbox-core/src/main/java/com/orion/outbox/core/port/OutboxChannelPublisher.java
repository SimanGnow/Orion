package com.orion.outbox.core.port;

import com.orion.event.core.delivery.OutboxDelivery;

/** 通过快照中记录的通道派发一条持久化投递。 */
@FunctionalInterface
public interface OutboxChannelPublisher {

    void publish(OutboxDelivery delivery);
}
