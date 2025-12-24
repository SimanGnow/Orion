package com.orion.starter.autoconfigure;

import com.orion.core.event.EventStore;
import com.orion.infrastructure.event.store.jpa.JpaDomainEventStore;
import com.orion.infrastructure.persistence.jpa.repository.DomainEventRecordRepository;
import com.orion.starter.properties.AuroraProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * Event Store Configuration
 * 
 * Supports multiple event store implementations:
 * - JPA event store (default)
 * - MongoDB event store (future)
 * - Redis event store (future)
 * 
 * @author siman
 * @since 2023/6/1
 */
@Slf4j
public class EventStoreConfig {

    /**
     * Configure JPA event store (default implementation)
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(
        prefix = "aurora.event-store",
        name = "type",
        havingValue = "jpa",
        matchIfMissing = true
    )
    public EventStore jpaDomainEventStore(
            DomainEventRecordRepository domainEventRecordRepository,
            AuroraProperties properties) {
        
        log.info("Configuring JPA domain event store");
        
        JpaDomainEventStore eventStore = new JpaDomainEventStore(domainEventRecordRepository);
        
        log.info("Event store configured with batch size: {}, retention days: {}",
                properties.getEventStore().getBatchSize(),
                properties.getEventStore().getRetentionDays());
        
        return eventStore;
    }
}