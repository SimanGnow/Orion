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
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.ApplicationContext;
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
@AutoConfiguration(after = OrionAutoConfig.class,
        afterName = "com.orion.jpa.config.OrionJpaAutoConfig")
public class OrionJpaStarterAutoConfig {

    /**
     * P2-7 / 2.1-K1 review / 2.1-K3 followup#2：consumer_id 解析顺序 {@code orion.event.consumer-id}
     * → {@code orion.kafka.consumer-group} → {@code spring.kafka.consumer.group-id}
     * → {@code orion.redis.stream.consumer-group} → {@code spring.application.name} → {@code __default__}。
     * <p>桥接 kafka / redis 消费组属性（纯 SpEL，不耦合 {@code KafkaEventBusProperties} / {@code RedisStreamProperties}）：
     * 不同 broker consumer-group 落不同 consumer_id，避免多 group 共用 (consumer_id, event_id) 幂等键互相误判重复。
     * <p>2.1-K1 review P1：Kafka 引入后若仅配 {@code orion.kafka.consumer-group} 而链中无此项，回退 app name / {@code __default__}，
     * 两 Kafka group 互相幂等跳过（同型 P2-7 Redis followup），故随 K1 补入链。kafka 先于 redis：双 broker 由 ADR-0005 §2.5
     * K5 守卫 fail-fast，正常仅一项配置；两者同设取 kafka（链序固定）。业务可用 orion.event.consumer-id 覆盖。
     * <p>2.1-K3 followup#2 P1：K3 消费组工厂链允许 {@code spring.kafka.consumer.group-id} 决定实际 Kafka group
     * （orion.kafka.consumer-group → spring.kafka.consumer.group-id → spring.application.name），本链须含同项且
     * 同序（紧随 orion.kafka.consumer-group，kafka 家族内、redis 项之前），否则仅用标准 Spring 配置的不同消费组
     * 共享 app-name/{@code __default__} consumer_id，跨组事件被误判重（幂等跳过 = 静默丢事件）。
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(ReceivedEventRepository.class)
    public IntegrationEventHandlerInvoker integrationEventHandlerInvoker(
            ReceivedEventRepository receivedEventRepository,
            @Value("${orion.event.consumer-id:${orion.kafka.consumer-group:${spring.kafka.consumer.group-id:${orion.redis.stream.consumer-group:${spring.application.name:__default__}}}}}") String consumerId) {
        return new IntegrationEventHandlerInvoker(receivedEventRepository, consumerId);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({IntegrationEventHandlerInvoker.class, ProjectionCheckpointStore.class})
    public AsyncProjectionRegistrar asyncProjectionRegistrar(
            IntegrationEventHandlerInvoker invoker,
            ProjectionCheckpointStore checkpointStore,
            ApplicationContext applicationContext) {
        // C3a 生产接线：扫描 Projection bean -> 注册为 envelope-aware handler 到 invoker。
        // opt-in：仅当 invoker（有 ReceivedEventRepository）+ checkpoint store 同时存在时装配。
        return new AsyncProjectionRegistrar(invoker, checkpointStore, applicationContext);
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
    public DomainEventCollector domainEventCollector(DomainEventBatchPublisher batchPublisher,
                                                     com.orion.spring.event.projection.InTransactionProjectionDispatcher inTransactionDispatcher) {
        // C2: DefaultDomainEventCollector 注入同事务投影派发器（beforeCommit 内 persistAndPublish 之后 dispatch）
        return new DefaultDomainEventCollector(batchPublisher, inTransactionDispatcher);
    }

    @Bean
    @ConditionalOnMissingBean
    public EventPublisherListener eventPublisherListener(EventBus eventBus,
                                                         OutboxEventService outboxEventService,
                                                         WorkerIdGenerator workerIdGenerator) {
        return new EventPublisherListener(eventBus, outboxEventService, workerIdGenerator);
    }
}
