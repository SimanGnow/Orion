package com.orion.starter.autoconfigure;

import com.orion.core.event.integration.IntegrationEventConverter;
import com.orion.core.event.bus.DomainEventBus;
import com.orion.event.bus.EventBus;
import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.core.event.DomainEventCollector;
import com.orion.core.outbox.OutboxEventFactory;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.spring.event.DefaultDomainEventCollector;
import com.orion.spring.event.EventPublisherListener;
import com.orion.infrastructure.event.bus.SimpleEventBusManager;
import com.orion.spring.event.domain.DomainProjectionRegistrar;
import com.orion.core.event.domain.DomainEventBatchPublisher;
import com.orion.core.event.domain.EventHandlerInvoker;
import com.orion.core.event.integration.IntegrationEventConversionManager;
import com.orion.spring.event.integration.TopicRegistry;
import com.orion.outbox.jpa.event.process.DomainEventBatchProcessor;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.starter.properties.TopicRegistryProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.util.Collection;

/**
 * @author siman
 * @since 2024/6/1
 */
@Slf4j
@AutoConfiguration
@ConditionalOnProperty(prefix = "orion", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(TopicRegistryProperties.class)
@Import({
        EventHandlerConfig.class,
        EventBusConfig.class
})
public class DomainEventAutoConfig {
    @Bean
    @ConditionalOnMissingBean
    public TopicRegistry topicRegistry(TopicRegistryProperties properties,
                                       ApplicationContext applicationContext) {
        log.info("Configuring TopicRegistry with scan-packages: {}, manual topics: {}",
                properties.getScanPackages(), properties.getTopics());

        return new TopicRegistry(
                properties.getScanPackages(),
                properties.getTopics(),
                applicationContext
        );
    }

    @Bean
    @ConditionalOnMissingBean(com.orion.event.bus.EventBus.class)
    public SimpleEventBusManager simpleEventBusManager(DomainEventBus domainEventBus, IntegrationEventBus integrationEventBus) {
        return new  SimpleEventBusManager(domainEventBus, integrationEventBus);
    }

    @Bean
    @ConditionalOnMissingBean
    public IntegrationEventConversionManager integrationEventConversionManager(Collection<IntegrationEventConverter<?, ?>> converters) {
        IntegrationEventConversionManager manager = new IntegrationEventConversionManager(converters);
        manager.init();
        return manager;
    }

    @Bean
    @ConditionalOnMissingBean
    public DomainEventBatchProcessor domainEventBatchProcessor(OutboxEventRepository outboxRepository,
                                                               OutboxEventFactory outboxEventFactory,
                                                               IntegrationEventConversionManager integrationEventConversionManager,
                                                               ApplicationEventPublisher applicationEventPublisher) {
        return new DomainEventBatchProcessor(outboxRepository,
                outboxEventFactory,
                integrationEventConversionManager,
                applicationEventPublisher);
    }

    @Bean
    @ConditionalOnMissingBean
    public DomainEventCollector domainEventCollector(DomainEventBatchPublisher batchPublisher) {
        return new DefaultDomainEventCollector(batchPublisher);
    }

    @Bean
    @ConditionalOnMissingBean
    public EventPublisherListener eventPublisherListener(EventBus eventBus,
                                                         OutboxEventService outboxEventService,
                                                         WorkerIdGenerator workerIdGenerator) {
        return new EventPublisherListener(eventBus, outboxEventService, workerIdGenerator);
    }

    @Bean
    @ConditionalOnMissingBean
    public DomainProjectionRegistrar domainProjectionRegistrar(EventHandlerInvoker eventHandlerInvoker,
                                                               ApplicationContext applicationContext) {
        DomainProjectionRegistrar domainProjectionRegistrar = new DomainProjectionRegistrar(eventHandlerInvoker);
        domainProjectionRegistrar.setApplicationContext(applicationContext);
        return domainProjectionRegistrar;
    }

}
