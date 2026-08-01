package com.orion.outbox.core.port;

import com.orion.event.core.delivery.OutboxDelivery;

/** Dispatches one persisted delivery through the channel recorded in its snapshot. */
@FunctionalInterface
public interface OutboxChannelPublisher {

    void publish(OutboxDelivery delivery);
}
