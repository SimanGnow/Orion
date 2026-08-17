package com.orion.spring.event.receive;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.core.receive.ReceivedEventRepository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/**
 * Spring transaction-aware receipt execution boundary.
 */
public class TransactionalReceiptAwareEventExecutor implements ReceiptAwareEventExecutor {

    private final ReceivedEventRepository repository;

    public TransactionalReceiptAwareEventExecutor(ReceivedEventRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
    }

    @Override
    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            rollbackFor = Exception.class)
    public void execute(
            DomainEventEnvelope<? extends DomainEvent> envelope,
            String consumerId,
            Runnable dispatch) {
        Objects.requireNonNull(envelope, "envelope must not be null");
        DomainEvent payload = Objects.requireNonNull(
                envelope.getPayload(), "payload must not be null");
        String eventId = payload.getId();
        requireText(eventId, "eventId");
        requireText(consumerId, "consumerId");
        Objects.requireNonNull(dispatch, "dispatch must not be null");

        if (repository.exists(consumerId, eventId)) {
            return;
        }

        repository.save(envelope, consumerId);
        dispatch.run();
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
