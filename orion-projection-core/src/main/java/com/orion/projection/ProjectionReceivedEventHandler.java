package com.orion.projection;

import com.orion.api.event.DomainEvent;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.receive.ReceivedEventHandler;

import java.util.Objects;

/**
 * Neutral broker-envelope binding for an asynchronous projection.
 *
 * @param <E> published domain-event contract
 */
public final class ProjectionReceivedEventHandler<E extends DomainEvent>
        implements ReceivedEventHandler<E> {

    private final Projection<E> projection;
    private final ProjectionCheckpointStore checkpointStore;

    public ProjectionReceivedEventHandler(
            Projection<E> projection,
            ProjectionCheckpointStore checkpointStore) {
        this.projection = Objects.requireNonNull(projection, "projection must not be null");
        this.checkpointStore = Objects.requireNonNull(
                checkpointStore, "checkpointStore must not be null");
    }

    @Override
    public void handle(ReceivedEventEnvelope<E> envelope) {
        Objects.requireNonNull(envelope, "envelope must not be null");
        BrokerPosition position = envelope.brokerPosition();
        if (position == null
                || position.shard() == null
                || position.shard().isBlank()
                || position.position() == null
                || position.position().isBlank()
                || position.kind() == null) {
            throw new IllegalStateException(
                    "asynchronous projection requires a complete broker position (projectionName="
                            + projection.projectionName() + ")");
        }

        projection.on(envelope.payload());
        checkpointStore.checkpoint(new NeutralProjectionCheckpoint(
                projection.projectionName(), position.shard(), position.position()));
    }

    private record NeutralProjectionCheckpoint(
            String projectionName,
            String shard,
            String lastProcessedPosition) implements ProjectionCheckpoint {

        @Override public String getProjectionName() { return projectionName; }
        @Override public String getShard() { return shard; }
        @Override public String getLastProcessedPosition() { return lastProcessedPosition; }
    }
}
