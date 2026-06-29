package com.orion.starter.jpa;

import com.orion.core.event.DomainEventCollector;
import com.orion.core.event.domain.DomainEventBatchPublisher;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.core.event.integration.IntegrationEventConversionManager;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.core.outbox.OutboxEventFactory;
import com.orion.event.bus.EventBus;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.event.process.DomainEventBatchProcessor;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.spring.event.DefaultDomainEventCollector;
import com.orion.spring.event.DefaultTransactionCommittedEventPublisher;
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
     * P2-7：consumer_id 解析顺序 {@code orion.event.consumer-id} → {@code orion.redis.stream.consumer-group}
     * → {@code spring.application.name} → {@code __default__}。
     * <p>桥接 redis 消费组属性（纯 SpEL，不耦合 RedisStreamProperties）：让不同 Redis consumer-group 落得不同
     * consumer_id，避免多 group 共用同一 (consumer_id, event_id) 幂等键而互相误判重复。业务可用 orion.event.consumer-id 覆盖。
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(ReceivedEventRepository.class)
    public IntegrationEventHandlerInvoker integrationEventHandlerInvoker(
            ReceivedEventRepository receivedEventRepository,
            @Value("${orion.event.consumer-id:${orion.redis.stream.consumer-group:${spring.application.name:__default__}}}") String consumerId) {
        return new IntegrationEventHandlerInvoker(receivedEventRepository, consumerId);
    }

    @Bean
    @ConditionalOnMissingBean
    @SuppressWarnings("deprecation") // P3-1a-3：IntegrationEventConversionManager 已 @Deprecated，兼容期内刻意保留装配（0 实现时为 no-op），阶段三 ExternalContractFilter 落地后随版本删除
    public DomainEventBatchProcessor domainEventBatchProcessor(
            OutboxEventRepository outboxRepository,
            OutboxEventFactory outboxEventFactory,
            IntegrationEventConversionManager integrationEventConversionManager,
            TransactionCommittedEventPublisher transactionCommittedEventPublisher) {
        return new DomainEventBatchProcessor(outboxRepository, outboxEventFactory,
                integrationEventConversionManager, transactionCommittedEventPublisher);
    }

    @Bean
    @ConditionalOnMissingBean(TransactionCommittedEventPublisher.class)
    public TransactionCommittedEventPublisher transactionCommittedEventPublisher(
            ApplicationEventPublisher applicationEventPublisher) {
        return new DefaultTransactionCommittedEventPublisher(applicationEventPublisher);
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
