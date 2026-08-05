package com.orion.jpa.store;

import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.core.exception.OrionEventSaveException;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.jpa.GenericDomainEventData;
import com.orion.core.event.AbstractEventStore;
import com.orion.jpa.entity.DomainEventRecord;
import com.orion.jpa.repository.DomainEventRecordRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
public class JpaDomainEventStore extends AbstractEventStore {
    private final DomainEventRecordRepository repository;
    /** P2-10：可选；在场时事件溯源加载走 upgrade-on-read（{@code event_type} + schema_version 升级链 + 类型路由），否则按 className 回退。 */
    private final EventTypeRegistry eventTypeRegistry;

    public JpaDomainEventStore(DomainEventRecordRepository repository) {
        this(repository, null);
    }

    public JpaDomainEventStore(DomainEventRecordRepository repository, EventTypeRegistry eventTypeRegistry) {
        this.repository = repository;
        this.eventTypeRegistry = eventTypeRegistry;
    }

    @Override
    @Transactional
    protected void doAppend(List<DomainEventEnvelope<?>> events) {
        try {
            log.debug("Saving {} events for aggregate {}", events.size(), events.getFirst().getArId());

            repository.saveAll(events.stream()
                    .map(DomainEventRecord::new)
                    .toList());

            log.debug("Successfully saved {} events for aggregate {}", events.size(), events.getFirst().getArId());
        } catch (Exception e) {
            log.error("Failed to save events record", e);
            throw new OrionEventSaveException("Failed to save events record", e);
        }
    }

    @Override
    protected List<DomainEventEnvelope<?>> doLoad(String aggregateIdentifier, int limit) {
        try {
            log.debug("Loading events for aggregate: {} with limit: {}", aggregateIdentifier, limit);

            List<DomainEventRecord> domainEventRecords = repository.findByAggregateId(aggregateIdentifier)
                    .stream()
                    .limit(limit)
                    .toList();
            
            List<DomainEventEnvelope<?>> result = domainEventRecords.stream()
                    .map(r -> GenericDomainEventData.fromRecord(r, eventTypeRegistry))
                    .collect(Collectors.toList());

            log.debug("Loaded {} events for aggregate: {}", result.size(), aggregateIdentifier);
            return result;
        } catch (Exception e) {
            log.error("Failed to load events for aggregate: {}", aggregateIdentifier, e);
            throw new RuntimeException("Failed to load events", e);
        }
    }

    @Override
    protected List<DomainEventEnvelope<?>> doLoad(String aggregateIdentifier, Instant headEventTime, Instant tailEventTime) {
        try {
            log.debug("Loading events for aggregate: {} between {} and {}",
                    aggregateIdentifier, headEventTime, tailEventTime);

            List<DomainEventRecord> domainEventRecords = repository.findByAggregateIdAndRaisedAtBetween(
                    aggregateIdentifier, headEventTime, tailEventTime);

            List<DomainEventEnvelope<?>> result = domainEventRecords.stream()
                    .map(r -> GenericDomainEventData.fromRecord(r, eventTypeRegistry))
                    .collect(Collectors.toList());

            log.debug("Loaded {} events for aggregate: {} in time range", result.size(), aggregateIdentifier);
            return result;
        } catch (Exception e) {
            log.error("Failed to load events for aggregate: {} in time range", aggregateIdentifier, e);
            throw new RuntimeException("Failed to load events", e);
        }
    }

    @Override
    public boolean exists(String aggregateIdentifier) {
        try {
            boolean exists = !repository.findByAggregateId(aggregateIdentifier).isEmpty();
            log.debug("Aggregate {} exists: {}", aggregateIdentifier, exists);
            return exists;
        } catch (Exception e) {
            log.error("Failed to check existence of aggregate: {}", aggregateIdentifier, e);
            return false;
        }
    }
}
