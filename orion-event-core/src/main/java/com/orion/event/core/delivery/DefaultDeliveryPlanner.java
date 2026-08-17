package com.orion.event.core.delivery;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.Delivery;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.metadata.MetadataResolver;
import com.orion.event.core.registry.RegisteredEvent;

import java.util.List;
import java.util.Objects;

/**
 * {@link DeliveryPlanner} 的默认纯 Java 实现。
 *
 * <p>构造参数冻结分布式 transport target；LOCAL_FIRST 仅在显式安全能力启用时规划双行，
 * 并把 capability 的精确 consumerId 写入两行 origin。</p>
 */
public final class DefaultDeliveryPlanner implements DeliveryPlanner {

    private final String transportTarget;
    private final LocalFirstDeliveryCapability localFirstCapability;
    private final MetadataResolver metadataResolver = new MetadataResolver();

    public DefaultDeliveryPlanner(String transportTarget) {
        this(
                transportTarget,
                LocalFirstDeliveryCapability.disabled(
                        "LOCAL_FIRST capability was not provided to the delivery planner"));
    }

    public DefaultDeliveryPlanner(
            String transportTarget,
            LocalFirstDeliveryCapability localFirstCapability) {
        this.transportTarget = transportTarget;
        this.localFirstCapability = Objects.requireNonNull(
                localFirstCapability, "localFirstCapability must not be null");
    }

    @Override
    public List<OutboxDelivery> plan(DomainEventEnvelope<? extends DomainEvent> event) {
        if (event == null) {
            throw new IllegalArgumentException("eventData must not be null");
        }
        DomainEvent payload = event.getPayload();
        if (payload == null) {
            throw new IllegalArgumentException("eventData.payload must not be null");
        }
        if (event.getTimestamp() == null) {
            throw new IllegalArgumentException("eventData.timestamp must not be null");
        }
        String eventId = event.getEventId();
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventData.eventId must not be blank");
        }
        if (!Objects.equals(eventId, payload.getId())) {
            throw new IllegalArgumentException(
                    "eventData.eventId must equal payload.getId: " + eventId + " != " + payload.getId());
        }

        var headers = metadataResolver.resolve(payload.getClass(), payload.getArId(), event.getEventId());
        RegisteredEvent registered = payload.getClass().getAnnotation(RegisteredEvent.class);
        validateRegisteredEvent(registered);
        String originConsumerId = headers.getDelivery() == Delivery.LOCAL_FIRST
                ? localFirstCapability.requireConsumerId()
                : null;
        if (headers.getDelivery() != Delivery.LOCAL) {
            validateDistributedMetadata(headers.getTopic(), registered);
        }
        if (headers.getDelivery() == Delivery.LOCAL) {
            return List.of(snapshot(
                    event, Channel.LOCAL, null, null, headers.getPartitionKey(), payload, registered, null));
        }
        if (headers.getDelivery() == Delivery.DISTRIBUTED) {
            return List.of(snapshot(
                    event,
                    Channel.DISTRIBUTED,
                    transportTarget,
                    headers.getTopic(),
                    headers.getPartitionKey(),
                    payload,
                    registered,
                    null));
        }
        if (headers.getDelivery() == Delivery.LOCAL_FIRST) {
            return List.of(
                    snapshot(
                            event,
                            Channel.LOCAL,
                            null,
                            null,
                            headers.getPartitionKey(),
                            payload,
                            registered,
                            originConsumerId),
                    snapshot(
                            event,
                            Channel.DISTRIBUTED,
                            transportTarget,
                            headers.getTopic(),
                            headers.getPartitionKey(),
                            payload,
                            registered,
                            originConsumerId));
        }
        if (headers.getDelivery() != null) {
            throw new UnsupportedOperationException(
                    "U3 non-local planner behavior is not implemented yet: " + headers.getDelivery());
        }
        throw new IllegalStateException("Delivery metadata is missing");
    }

    private static OutboxDelivery snapshot(
            DomainEventEnvelope<? extends DomainEvent> event,
            Channel channel,
            String target,
            String topic,
            String partitionKey,
            DomainEvent payload,
            RegisteredEvent registered,
            String originConsumerId) {
        String eventType = registered != null ? registered.type() : payload.getClass().getName();
        int schemaVersion = registered != null ? registered.version() : 1;
        return new OutboxDelivery(
                event,
                channel,
                target,
                topic,
                partitionKey,
                eventType,
                schemaVersion,
                originConsumerId);
    }

    private void validateDistributedMetadata(String topic, RegisteredEvent registered) {
        if (transportTarget == null || transportTarget.isBlank()) {
            throw new IllegalArgumentException("transportTarget must not be blank for distributed delivery");
        }
        if (topic == null || topic.isBlank()) {
            throw new IllegalArgumentException("@Published.topic must not be blank for distributed delivery");
        }
        if (registered == null) {
            throw new IllegalArgumentException("@RegisteredEvent is required for distributed delivery");
        }
    }

    private static void validateRegisteredEvent(RegisteredEvent registered) {
        if (registered == null) {
            return;
        }
        if (registered.type().isBlank()) {
            throw new IllegalArgumentException("@RegisteredEvent.type must not be blank");
        }
        if (registered.version() <= 0) {
            throw new IllegalArgumentException("@RegisteredEvent.version must be positive");
        }
    }
}
