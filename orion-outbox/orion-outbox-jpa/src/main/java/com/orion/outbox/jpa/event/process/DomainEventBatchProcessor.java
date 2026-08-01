package com.orion.outbox.jpa.event.process;

import com.orion.api.event.data.EventData;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.domain.DomainEventBatchPublisher;
import com.orion.core.event.domain.DomainEventEnvelope;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.DurableEventPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.CollectionUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Aggregates collected domain events into the neutral durable publishing path.
 *
 * <p>This adapter owns neither a transaction nor JPA Outbox entity creation. The caller transaction is validated,
 * planned and appended exclusively by {@link DurableEventPublisher}.</p>
 */
@Slf4j
public class DomainEventBatchProcessor implements DomainEventBatchPublisher {

    private final DurableEventPublisher durableEventPublisher;

    public DomainEventBatchProcessor(DurableEventPublisher durableEventPublisher) {
        this.durableEventPublisher = Objects.requireNonNull(
                durableEventPublisher, "durableEventPublisher must not be null");
    }

    /**
     * Converts collected core events to neutral snapshots and delegates their complete batch to the durable entrance.
     *
     * @param envelopes aggregate event envelopes collected inside the caller transaction
     */
    @Override
    public void persistAndPublish(List<DomainEventEnvelope> envelopes) {
        if (CollectionUtils.isEmpty(envelopes)) {
            return;
        }

        List<EventData<? extends com.orion.api.event.DomainEvent>> events = new ArrayList<>();
        for (DomainEventEnvelope envelope : envelopes) {
            for (DomainEvent event : envelope.events()) {
                events.add(DomainEventDataSnapshot.from(event));
            }
        }
        if (events.isEmpty()) {
            return;
        }

        log.debug("Planning {} aggregate events from {} envelopes", events.size(), envelopes.size());
        durableEventPublisher.publishAll(this, List.copyOf(events));
    }
}
