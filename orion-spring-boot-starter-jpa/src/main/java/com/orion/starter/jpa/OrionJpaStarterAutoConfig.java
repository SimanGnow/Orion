package com.orion.starter.jpa;

import com.orion.core.event.DomainEventCollector;
import com.orion.core.event.domain.DomainEventBatchPublisher;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.event.bus.EventBusImplementation;
import com.orion.event.core.delivery.DefaultDeliveryPlanner;
import com.orion.event.core.delivery.DeliveryPlanner;
import com.orion.event.core.delivery.DurableEventPublisher;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.OutboxDeliveryWriter;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.event.process.DomainEventBatchProcessor;
import com.orion.spring.event.DefaultDomainEventCollector;
import com.orion.spring.event.DefaultDurableEventPublisher;
import com.orion.spring.event.DefaultTransactionCommittedEventPublisher;
import com.orion.spring.event.EventPublisherListener;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;

import java.util.List;

/**
 * P1-7: starter-jpa 的持久化事件链装配——从原 starter 的 {@code DomainEventAutoConfig} /
 * {@code EventHandlerConfig} 摘出所有<b>JPA/Outbox 绑定</b>的 bean。依赖的实现 bean 来自：
 * {@code ReceivedEventRepository}←orion-jpa；{@code OutboxEventService}/{@code WorkerIdGenerator}←orion-outbox-jpa；
 * {@code DurableEventPublisher} 是 U2 唯一事务内 Outbox 计划入口。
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
    public ReceivedEventHandlerInvoker receivedEventHandlerInvoker(
            ReceivedEventRepository receivedEventRepository,
            EventHandlerRegistry eventHandlerRegistry,
            @Value("${orion.event.consumer-id:${orion.kafka.consumer-group:${spring.kafka.consumer.group-id:${orion.redis.stream.consumer-group:${spring.application.name:__default__}}}}}") String consumerId) {
        return new ReceivedEventHandlerInvoker(receivedEventRepository, eventHandlerRegistry, consumerId);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(ReceivedEventRepository.class)
    public IntegrationEventHandlerInvoker integrationEventHandlerInvoker(
            ReceivedEventHandlerInvoker receivedEventHandlerInvoker,
            EventHandlerRegistry eventHandlerRegistry) {
        return new IntegrationEventHandlerInvoker(receivedEventHandlerInvoker, eventHandlerRegistry);
    }

    @Bean
    @ConditionalOnMissingBean(DeliveryPlanner.class)
    public DeliveryPlanner deliveryPlanner(ObjectProvider<EventBusImplementation> distributedPublishers) {
        EventBusImplementation distributedPublisher = resolveSingleDistributedPublisher(
                distributedPublishers, "delivery planning");
        String transportTarget = distributedPublisher == null ? null : distributedPublisher.type();
        if (transportTarget != null && transportTarget.isBlank()) {
            throw new IllegalStateException("EventBusImplementation.type() must not be blank");
        }
        return new DefaultDeliveryPlanner(transportTarget);
    }

    @Bean
    @ConditionalOnMissingBean(DurableEventPublisher.class)
    public DurableEventPublisher durableEventPublisher(
            DeliveryPlanner deliveryPlanner,
            OutboxDeliveryWriter outboxDeliveryWriter,
            TransactionCommittedEventPublisher transactionCommittedEventPublisher,
            ObjectProvider<EventBusImplementation> distributedPublishers) {
        boolean distributedDeliveryEnabled = resolveSingleDistributedPublisher(
                distributedPublishers, "durable publishing") != null;
        return new DefaultDurableEventPublisher(
                deliveryPlanner, outboxDeliveryWriter, transactionCommittedEventPublisher, distributedDeliveryEnabled);
    }

    @Bean
    @ConditionalOnMissingBean
    public DomainEventBatchProcessor domainEventBatchProcessor(DurableEventPublisher durableEventPublisher) {
        return new DomainEventBatchProcessor(durableEventPublisher);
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
    public EventPublisherListener eventPublisherListener(OutboxEventService outboxEventService,
                                                         WorkerIdGenerator workerIdGenerator,
                                                         OutboxDeliveryReader outboxDeliveryReader,
                                                         OutboxChannelPublisher outboxChannelPublisher) {
        return new EventPublisherListener(
                outboxEventService,
                workerIdGenerator,
                outboxDeliveryReader,
                outboxChannelPublisher);
    }

    private static EventBusImplementation resolveSingleDistributedPublisher(
            ObjectProvider<EventBusImplementation> distributedPublishers,
            String usage) {
        List<EventBusImplementation> candidates = distributedPublishers.orderedStream().toList();
        if (candidates.size() > 1) {
            throw new IllegalStateException(
                    "At most one EventBusImplementation may be active for U2 " + usage + "; found "
                            + candidates.size());
        }
        return candidates.isEmpty() ? null : candidates.getFirst();
    }
}
