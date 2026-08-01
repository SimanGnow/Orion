package com.orion.outbox.core.service;

import com.orion.api.event.EventProcessingMode;
import com.orion.event.bus.DomainEventBus;
import com.orion.event.bus.EventBusImplementation;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.outbox.core.port.OutboxChannelPublisher;

import java.util.Objects;

/**
 * Dispatches one immutable Outbox snapshot without recalculating its route.
 */
public final class DefaultOutboxChannelPublisher implements OutboxChannelPublisher {

    private final DomainEventBus domainEventBus;
    private final EventBusImplementation distributedPublisher;

    /**
     * @param distributedPublisher the single active neutral broker publisher; nullable for LOCAL-only applications
     */
    public DefaultOutboxChannelPublisher(
            DomainEventBus domainEventBus,
            EventBusImplementation distributedPublisher) {
        this.domainEventBus = Objects.requireNonNull(domainEventBus, "domainEventBus must not be null");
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
            domainEventBus.publish(EventProcessingMode.SYNC, DomainEventDataSnapshot.from(delivery));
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
