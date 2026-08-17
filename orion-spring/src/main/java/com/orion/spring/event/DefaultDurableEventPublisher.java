package com.orion.spring.event;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DeliveryPlanner;
import com.orion.event.core.delivery.DurableEventPublisher;
import com.orion.event.core.delivery.LocalFirstDeliveryCapability;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.outbox.core.port.OutboxDeliveryWriter;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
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
    private final LocalFirstDeliveryCapability localFirstCapability;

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
        this(
                deliveryPlanner,
                outboxDeliveryWriter,
                committedEventPublisher,
                distributedDeliveryEnabled,
                LocalFirstDeliveryCapability.disabled(
                        "LOCAL_FIRST capability was not provided to the durable publisher"));
    }

    public DefaultDurableEventPublisher(
            DeliveryPlanner deliveryPlanner,
            OutboxDeliveryWriter outboxDeliveryWriter,
            TransactionCommittedEventPublisher committedEventPublisher,
            boolean distributedDeliveryEnabled,
            LocalFirstDeliveryCapability localFirstCapability) {
        this.deliveryPlanner = Objects.requireNonNull(deliveryPlanner, "deliveryPlanner must not be null");
        this.outboxDeliveryWriter = Objects.requireNonNull(outboxDeliveryWriter, "outboxDeliveryWriter must not be null");
        this.committedEventPublisher = Objects.requireNonNull(
                committedEventPublisher, "committedEventPublisher must not be null");
        this.distributedDeliveryEnabled = distributedDeliveryEnabled;
        this.localFirstCapability = Objects.requireNonNull(
                localFirstCapability, "localFirstCapability must not be null");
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

        requireDeclaredCapabilities(events);
        List<OutboxDelivery> deliveries = planAll(events);
        List<OutboxDeliveryKey> keys = validateDeliveryBatch(deliveries);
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
            validatePlannedEvent(event, planned);
            deliveries.addAll(planned);
        }
        return List.copyOf(deliveries);
    }

    private List<OutboxDeliveryKey> validateDeliveryBatch(List<OutboxDelivery> deliveries) {
        Set<OutboxDeliveryKey> uniqueKeys = new HashSet<>();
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
                        "DISTRIBUTED delivery requires exactly one EventTransport");
            }
            keys.add(key);
        }
        return List.copyOf(keys);
    }

    private void requireDeclaredCapabilities(
            List<? extends DomainEventEnvelope<? extends DomainEvent>> events) {
        for (DomainEventEnvelope<? extends DomainEvent> event : events) {
            if (event == null || event.getPayload() == null) {
                continue;
            }
            Published published = event.getPayload().getClass().getAnnotation(Published.class);
            if (published != null && published.delivery() == Delivery.LOCAL_FIRST) {
                localFirstCapability.requireConsumerId();
            }
        }
    }

    private void validatePlannedEvent(
            DomainEventEnvelope<? extends DomainEvent> event,
            List<OutboxDelivery> planned) {
        DomainEvent payload = Objects.requireNonNull(
                event, "event must not be null").getPayload();
        Objects.requireNonNull(payload, "event.payload must not be null");
        Published published = payload.getClass().getAnnotation(Published.class);
        Delivery declaredDelivery = published == null ? Delivery.LOCAL : published.delivery();

        EnumSet<Channel> actualChannels = EnumSet.noneOf(Channel.class);
        for (OutboxDelivery delivery : planned) {
            if (delivery == null) {
                throw new IllegalArgumentException("delivery must not be null");
            }
            DomainEventEnvelope<? extends DomainEvent> plannedEvent = delivery.eventData();
            if (plannedEvent == null
                    || !Objects.equals(event.getEventId(), plannedEvent.getEventId())
                    || event.getPayload() != plannedEvent.getPayload()
                    || !Objects.equals(event.getArId(), plannedEvent.getArId())
                    || !Objects.equals(event.getTimestamp(), plannedEvent.getTimestamp())) {
                throw new IllegalArgumentException(
                        "Delivery planner must preserve the input event envelope for "
                                + event.getEventId());
            }
            actualChannels.add(delivery.channel());
        }

        if (declaredDelivery == Delivery.LOCAL_FIRST) {
            EnumSet<Channel> expected = EnumSet.of(Channel.LOCAL, Channel.DISTRIBUTED);
            if (planned.size() != 2 || !actualChannels.equals(expected)) {
                throw new IllegalArgumentException(
                        "LOCAL_FIRST planner must produce exactly LOCAL and DISTRIBUTED deliveries for event: "
                                + event.getEventId());
            }
            String consumerId = localFirstCapability.requireConsumerId();
            if (planned.stream().anyMatch(
                    delivery -> !consumerId.equals(delivery.originConsumerId()))) {
                throw new IllegalArgumentException(
                        "LOCAL_FIRST deliveries must carry canonical originConsumerId " + consumerId);
            }
            return;
        }

        Channel expectedChannel = declaredDelivery == Delivery.DISTRIBUTED
                ? Channel.DISTRIBUTED
                : Channel.LOCAL;
        if (planned.size() != 1 || actualChannels.size() != 1
                || !actualChannels.contains(expectedChannel)) {
            throw new IllegalArgumentException(
                    "Delivery planner result does not match declared " + declaredDelivery
                            + " delivery for event: " + event.getEventId());
        }
        if (planned.getFirst().originConsumerId() != null) {
            throw new IllegalArgumentException(
                    "Ordinary " + declaredDelivery
                            + " delivery must not carry originConsumerId for event: "
                            + event.getEventId());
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
