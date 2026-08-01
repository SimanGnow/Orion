package com.orion.starter.jpa;

import com.orion.core.event.DomainEventCollector;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.event.bus.EventBus;
import com.orion.event.core.delivery.DurableEventPublisher;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.event.process.DomainEventBatchProcessor;
import com.orion.spring.event.DefaultTransactionCommittedEventPublisher;
import com.orion.spring.event.EventPublisherListener;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * P1-7 starter-jpa：在 JPA/Outbox 能力 bean（mock 替身）存在时，装配 outbox 持久化事件链；
 * {@code integrationEventHandlerInvoker} 仅当存在 {@code ReceivedEventRepository} 时装配。
 * 真实 H2/MySQL 端到端由 P0-9 IT 覆盖；本处聚焦 autoconfig 装配与 @ConditionalOnBean 门控。
 */
@DisplayName("starter-jpa 自动配置（outbox 持久化事件链）")
class StarterJpaAutoConfigurationTest {

    /** starter-jpa autoconfig + JPA/Outbox 能力 bean 的 mock 替身（构造期不触库）。 */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OrionJpaStarterAutoConfig.class))
            .withBean(DurableEventPublisher.class, () -> mock(DurableEventPublisher.class))
            .withBean(OutboxEventService.class, () -> mock(OutboxEventService.class))
            .withBean(WorkerIdGenerator.class, () -> mock(WorkerIdGenerator.class))
            .withBean(OutboxDeliveryReader.class, () -> mock(OutboxDeliveryReader.class))
            .withBean(OutboxChannelPublisher.class, () -> mock(OutboxChannelPublisher.class))
            .withBean(EventBus.class, () -> mock(EventBus.class))
            .withBean(EventHandlerRegistry.class, EventHandlerRegistry::new)
            // C2: InTransactionProjectionDispatcher 由 CoreEventConfig（starter-core）装配；
            // 生产 starter-jpa + starter-core 同时加载，本隔离测试补 dispatcher bean 以还原生产组合。
            .withBean(InTransactionProjectionDispatcher.class, InTransactionProjectionDispatcher::new);

    @Test
    @DisplayName("JPA bean 就绪时装配 outbox 链 + 集成 invoker")
    void registersOutboxChainAndIntegrationInvoker() {
        runner.withBean(ReceivedEventRepository.class, () -> mock(ReceivedEventRepository.class)).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(DomainEventBatchProcessor.class);
            assertThat(context).hasSingleBean(DomainEventCollector.class);
            assertThat(context).hasSingleBean(EventPublisherListener.class);
            assertThat(context).hasSingleBean(ReceivedEventHandlerInvoker.class);
            assertThat(context).hasSingleBean(IntegrationEventHandlerInvoker.class);
        });
    }

    @Test
    @DisplayName("无 ReceivedEventRepository 时集成 invoker 不装配")
    void integrationInvokerBacksOffWithoutReceivedEventRepository() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(IntegrationEventHandlerInvoker.class);
            assertThat(context).doesNotHaveBean(ReceivedEventHandlerInvoker.class);
            assertThat(context).hasSingleBean(DomainEventBatchProcessor.class);
        });
    }

    @Test
    @DisplayName("默认装配 DefaultTransactionCommittedEventPublisher 作为端口实现")
    void registersDefaultTransactionCommittedEventPublisherByDefault() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(TransactionCommittedEventPublisher.class);
            assertThat(context.getBean(TransactionCommittedEventPublisher.class))
                    .isInstanceOf(DefaultTransactionCommittedEventPublisher.class);
            // DomainEventBatchProcessor 经统一 durable 入口注入，正常装配
            assertThat(context).hasSingleBean(DomainEventBatchProcessor.class);
        });
    }

    @Test
    @DisplayName("用户提供自定义 TransactionCommittedEventPublisher bean 时默认适配器退让")
    void defaultPublisherBacksOffWhenCustomPortBeanProvided() {
        // GA-0b review followup [P2]：@ConditionalOnMissingBean(TransactionCommittedEventPublisher.class)
        // 按接口类型判断——业务提供自定义端口实现时，默认 DefaultTransactionCommittedEventPublisher 不注册，
        // 默认 committed-event 适配器退让，不影响 batch processor 的 durable 入口装配。
        TransactionCommittedEventPublisher customPublisher = new TransactionCommittedEventPublisher() {
            @Override public void publishDomainEvents(Object source, java.util.List events) { }
            @Override public void publishIntegrationEvents(Object source, java.util.List events) { }
        };
        runner.withBean(TransactionCommittedEventPublisher.class, () -> customPublisher).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(TransactionCommittedEventPublisher.class);
            assertThat(context.getBean(TransactionCommittedEventPublisher.class))
                    .isSameAs(customPublisher);
            assertThat(context).doesNotHaveBean(DefaultTransactionCommittedEventPublisher.class);
            assertThat(context).hasSingleBean(DomainEventBatchProcessor.class);
        });
    }

    @Test
    @DisplayName("consumer_id 桥接 orion.redis.stream.consumer-group（不同 group 落不同 consumer_id）")
    void consumerIdBridgesRedisConsumerGroupProperty() {
        runner.withBean(ReceivedEventRepository.class, () -> mock(ReceivedEventRepository.class))
                .withPropertyValues("orion.redis.stream.consumer-group=consumer-B")
                .run(context -> assertThat(context.getBean(IntegrationEventHandlerInvoker.class).getConsumerId())
                        .isEqualTo("consumer-B"));
    }

    @Test
    @DisplayName("2.1-K1：consumer_id 桥接 orion.kafka.consumer-group（Kafka group 落不同 consumer_id）")
    void consumerIdBridgesKafkaConsumerGroupProperty() {
        runner.withBean(ReceivedEventRepository.class, () -> mock(ReceivedEventRepository.class))
                .withPropertyValues("orion.kafka.consumer-group=consumer-K")
                .run(context -> assertThat(context.getBean(IntegrationEventHandlerInvoker.class).getConsumerId())
                        .isEqualTo("consumer-K"));
    }

    @Test
    @DisplayName("2.1-K3 followup#2：consumer_id 桥接 spring.kafka.consumer.group-id（标准 Spring 配置身份一致）")
    void consumerIdBridgesSpringKafkaGroupIdProperty() {
        runner.withBean(ReceivedEventRepository.class, () -> mock(ReceivedEventRepository.class))
                .withPropertyValues("spring.kafka.consumer.group-id=std-group")
                .run(context -> assertThat(context.getBean(IntegrationEventHandlerInvoker.class).getConsumerId())
                        .isEqualTo("std-group"));
    }

    @Test
    @DisplayName("2.1-K3 followup#2：orion.kafka.consumer-group 优先于 spring.kafka.consumer.group-id（对齐工厂 group 链序）")
    void consumerIdPrefersOrionKafkaGroupOverSpringKafkaGroupId() {
        runner.withBean(ReceivedEventRepository.class, () -> mock(ReceivedEventRepository.class))
                .withPropertyValues("orion.kafka.consumer-group=consumer-K",
                        "spring.kafka.consumer.group-id=std-group")
                .run(context -> assertThat(context.getBean(IntegrationEventHandlerInvoker.class).getConsumerId())
                        .isEqualTo("consumer-K"));
    }

    @Test
    @DisplayName("2.1-K3 followup#2：spring.kafka.consumer.group-id 先于 orion.redis.stream.consumer-group（kafka 家族链序）")
    void consumerIdPrefersSpringKafkaGroupIdOverRedisConsumerGroup() {
        runner.withBean(ReceivedEventRepository.class, () -> mock(ReceivedEventRepository.class))
                .withPropertyValues("spring.kafka.consumer.group-id=std-group",
                        "orion.redis.stream.consumer-group=consumer-B")
                .run(context -> assertThat(context.getBean(IntegrationEventHandlerInvoker.class).getConsumerId())
                        .isEqualTo("std-group"));
    }

    @Test
    @DisplayName("2.1-K1：kafka consumer-group 先于 redis（链序固定，两者同设取 kafka）")
    void consumerIdPrefersKafkaConsumerGroupOverRedisWhenBothSet() {
        runner.withBean(ReceivedEventRepository.class, () -> mock(ReceivedEventRepository.class))
                .withPropertyValues("orion.kafka.consumer-group=consumer-K",
                        "orion.redis.stream.consumer-group=consumer-B")
                .run(context -> assertThat(context.getBean(IntegrationEventHandlerInvoker.class).getConsumerId())
                        .isEqualTo("consumer-K"));
    }

    @Test
    @DisplayName("orion.event.consumer-id 显式覆盖优先于 redis consumer-group")
    void consumerIdPrefersExplicitOrionEventProperty() {
        runner.withBean(ReceivedEventRepository.class, () -> mock(ReceivedEventRepository.class))
                .withPropertyValues("orion.event.consumer-id=explicit-id",
                        "orion.redis.stream.consumer-group=consumer-B")
                .run(context -> assertThat(context.getBean(IntegrationEventHandlerInvoker.class).getConsumerId())
                        .isEqualTo("explicit-id"));
    }

    @Test
    @DisplayName("均未配置时 consumer_id 落 __default__")
    void consumerIdDefaultsWhenNothingConfigured() {
        runner.withBean(ReceivedEventRepository.class, () -> mock(ReceivedEventRepository.class))
                .run(context -> assertThat(context.getBean(IntegrationEventHandlerInvoker.class).getConsumerId())
                        .isEqualTo("__default__"));
    }
}
