package com.orion.outbox.core.service;

import com.orion.event.bus.EventBusImplementation;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.domain.EventDispatcher;
import com.orion.outbox.core.port.OutboxChannelPublisher;

import java.util.Objects;

/**
 * Dispatches one immutable Outbox snapshot without recalculating its route.
 */
public final class DefaultOutboxChannelPublisher implements OutboxChannelPublisher {

    private final EventDispatcher eventDispatcher;
    private final EventBusImplementation distributedPublisher;

    /**
     * @param distributedPublisher the single active neutral broker publisher; nullable for LOCAL-only applications
     */
    public DefaultOutboxChannelPublisher(
            EventDispatcher eventDispatcher,
            EventBusImplementation distributedPublisher) {
        this.eventDispatcher = Objects.requireNonNull(eventDispatcher, "eventDispatcher must not be null");
        this.distributedPublisher = distributedPublisher;
    }

    @Override
    public void publish(OutboxDelivery delivery) {
        if (delivery == null) {
            throw new IllegalArgumentException("delivery must not be null");
        }
        Channel channel = delivery.channel();
        if (channel == null) {
            throw new IllegalArgumentException("delivery.channel must not be null");
        }
        if (channel == Channel.LOCAL) {
            eventDispatcher.dispatch(com.orion.api.event.EventProcessingMode.SYNC,
                    DomainEventDataSnapshot.from(delivery));
            return;
        }
        if (channel == Channel.DISTRIBUTED) {
            if (distributedPublisher == null) {
                throw new IllegalStateException("No distributed broker publisher is configured");
            }
            distributedPublisher.publish(delivery);
            return;
        }
        throw new IllegalArgumentException("Unsupported delivery channel: " + channel);
    }
}
