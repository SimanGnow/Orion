package com.orion.spring.event;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DeliveryPlanner;
import com.orion.event.core.delivery.DurableEventPublisher;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.port.OutboxDeliveryWriter;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 在调用方已有事务中规划并追加不可变投递快照。
 */
public final class DefaultDurableEventPublisher implements DurableEventPublisher {

    private final DeliveryPlanner deliveryPlanner;
    private final OutboxDeliveryWriter outboxDeliveryWriter;
    private final TransactionCommittedEventPublisher committedEventPublisher;
    private final boolean distributedDeliveryEnabled;

    public DefaultDurableEventPublisher(
            DeliveryPlanner deliveryPlanner,
            OutboxDeliveryWriter outboxDeliveryWriter,
            TransactionCommittedEventPublisher committedEventPublisher) {
        this(deliveryPlanner, outboxDeliveryWriter, committedEventPublisher, false);
    }

    /**
     * 生产装配提供是否存在且仅存在一个中性 broker 的信息。保留的三参数构造器对 DISTRIBUTED 投递主动快速失败，
     * 防止自定义装配绕过 U2 守卫。
     */
    public DefaultDurableEventPublisher(
            DeliveryPlanner deliveryPlanner,
            OutboxDeliveryWriter outboxDeliveryWriter,
            TransactionCommittedEventPublisher committedEventPublisher,
            boolean distributedDeliveryEnabled) {
        this.deliveryPlanner = Objects.requireNonNull(deliveryPlanner, "deliveryPlanner must not be null");
        this.outboxDeliveryWriter = Objects.requireNonNull(outboxDeliveryWriter, "outboxDeliveryWriter must not be null");
        this.committedEventPublisher = Objects.requireNonNull(
                committedEventPublisher, "committedEventPublisher must not be null");
        this.distributedDeliveryEnabled = distributedDeliveryEnabled;
    }

    @Override
    public void publish(Object source, DomainEventEnvelope<? extends DomainEvent> event) {
        publishAll(source, List.of(event));
    }

    @Override
    public void publishAll(Object source, List<? extends DomainEventEnvelope<? extends DomainEvent>> events) {
        if (events == null) {
            throw new IllegalArgumentException("events must not be null");
        }
        if (events.isEmpty()) {
            return;
        }
        requireCallerTransaction();
        Objects.requireNonNull(source, "source must not be null");

        rejectDeclaredLocalFirst(events);
        List<OutboxDelivery> deliveries = planAll(events);
        List<OutboxDeliveryKey> keys = validateU2DeliveryBatch(deliveries);
        outboxDeliveryWriter.appendAll(deliveries);
        committedEventPublisher.publishDeliveries(source, keys);
    }

    private List<OutboxDelivery> planAll(List<? extends DomainEventEnvelope<? extends DomainEvent>> events) {
        List<OutboxDelivery> deliveries = new ArrayList<>();
        for (DomainEventEnvelope<? extends DomainEvent> event : events) {
            List<OutboxDelivery> planned = deliveryPlanner.plan(event);
            if (planned == null || planned.isEmpty()) {
                throw new IllegalStateException("Delivery planner must produce at least one delivery");
            }
            deliveries.addAll(planned);
        }
        return List.copyOf(deliveries);
    }

    private List<OutboxDeliveryKey> validateU2DeliveryBatch(List<OutboxDelivery> deliveries) {
        Set<OutboxDeliveryKey> uniqueKeys = new HashSet<>();
        Map<String, EnumSet<Channel>> channelsByEventId = new HashMap<>();
        List<OutboxDeliveryKey> keys = new ArrayList<>(deliveries.size());

        for (OutboxDelivery delivery : deliveries) {
            if (delivery == null) {
                throw new IllegalArgumentException("delivery must not be null");
            }
            OutboxDeliveryKey key = OutboxDeliveryKey.from(delivery);
            if (!uniqueKeys.add(key)) {
                throw new IllegalArgumentException("duplicate delivery key in durable batch: " + key);
            }
            if (key.channel() == Channel.DISTRIBUTED && !distributedDeliveryEnabled) {
                throw new IllegalStateException(
                        "DISTRIBUTED delivery requires exactly one EventTransport in U2");
            }
            EnumSet<Channel> channels = channelsByEventId.computeIfAbsent(
                    key.eventId(), ignored -> EnumSet.noneOf(Channel.class));
            channels.add(key.channel());
            if (channels.size() > 1) {
                throw new IllegalArgumentException(
                        "LOCAL_FIRST delivery is disabled in U2 for event: " + key.eventId());
            }
            keys.add(key);
        }
        return List.copyOf(keys);
    }

    private static void rejectDeclaredLocalFirst(
            List<? extends DomainEventEnvelope<? extends DomainEvent>> events) {
        for (DomainEventEnvelope<? extends DomainEvent> event : events) {
            if (event == null || event.getPayload() == null) {
                continue;
            }
            Published published = event.getPayload().getClass().getAnnotation(Published.class);
            if (published != null && published.delivery() == Delivery.LOCAL_FIRST) {
                throw new IllegalArgumentException(
                        "LOCAL_FIRST delivery is disabled in U2 for event: " + event.getPayload().getId());
            }
        }
    }

    private static void requireCallerTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Durable event publishing requires an active caller transaction");
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException(
                    "Durable event publishing requires active transaction synchronization for AFTER_COMMIT dispatch");
        }
    }
}
