package com.orion.starter.jpa;

import com.orion.core.event.DomainEventCollector;
import com.orion.core.event.domain.DomainEventBatchPublisher;
import com.orion.core.event.integration.IntegrationEventConversionManager;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.core.outbox.OutboxEventFactory;
import com.orion.event.bus.EventBus;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.event.process.DomainEventBatchProcessor;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.spring.event.DefaultDomainEventCollector;
import com.orion.spring.event.EventPublisherListener;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;

/**
 * P1-7: starter-jpa 的持久化事件链装配——从原 starter 的 {@code DomainEventAutoConfig} /
 * {@code EventHandlerConfig} 摘出所有<b>JPA/Outbox 绑定</b>的 bean。依赖的实现 bean 来自：
 * {@code ReceivedEventRepository}←orion-jpa；{@code OutboxEventService}/{@code OutboxEventRepository}/
 * {@code OutboxEventFactory}/{@code WorkerIdGenerator}←orion-outbox-jpa。
 * <p>{@code integrationEventHandlerInvoker} 加 {@code @ConditionalOnBean(ReceivedEventRepository)}：
 * 无 JPA 持久化时不装配（与 starter-core 的 ObjectProvider 协作）。</p>
 */
@AutoConfiguration(after = OrionAutoConfig.class)
public class OrionJpaStarterAutoConfig {

    /**
     * P2-7：consumer_id 取 {@code orion.event.consumer-id}，默认 {@code spring.application.name}，再默认 {@code __default__}
     * （等价 RedisStreamProperties.consumerGroup 的默认口径，但不耦合 redis——本 invoker 在 redis-agnostic 的 starter-jpa 装配）。
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(ReceivedEventRepository.class)
    public IntegrationEventHandlerInvoker integrationEventHandlerInvoker(
            ReceivedEventRepository receivedEventRepository,
            @Value("${orion.event.consumer-id:${spring.application.name:__default__}}") String consumerId) {
        return new IntegrationEventHandlerInvoker(receivedEventRepository, consumerId);
    }

    @Bean
    @ConditionalOnMissingBean
    public DomainEventBatchProcessor domainEventBatchProcessor(
            OutboxEventRepository outboxRepository,
            OutboxEventFactory outboxEventFactory,
            IntegrationEventConversionManager integrationEventConversionManager,
            ApplicationEventPublisher applicationEventPublisher) {
        return new DomainEventBatchProcessor(outboxRepository, outboxEventFactory,
                integrationEventConversionManager, applicationEventPublisher);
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
}
