package com.orion.starter.jpa;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.core.event.DomainEventCollector;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.event.bus.EventBus;
import com.orion.event.bus.EventBusImplementation;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DeliveryPlanner;
import com.orion.event.core.delivery.DurableEventPublisher;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.OutboxDeliveryWriter;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.event.process.DomainEventBatchProcessor;
import com.orion.spring.event.DefaultDurableEventPublisher;
import com.orion.spring.event.DefaultTransactionCommittedEventPublisher;
import com.orion.spring.event.EventPublisherListener;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
            .withConfiguration(AutoConfigurations.of(
                    OrionJpaStarterAutoConfig.class,
                    OrionJpaStarterDurablePublisherAutoConfig.class,
                    OrionJpaStarterDomainEventAutoConfig.class,
                    OrionJpaStarterSnapshotDispatchAutoConfig.class))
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

    private final ApplicationContextRunner durableRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    OrionAutoConfig.class,
                    OrionJpaStarterAutoConfig.class,
                    OrionJpaStarterDurablePublisherAutoConfig.class,
                    OrionJpaStarterDomainEventAutoConfig.class,
                    OrionJpaStarterSnapshotDispatchAutoConfig.class))
            .withBean(RecordingOutboxDeliveryWriter.class, RecordingOutboxDeliveryWriter::new)
            .withBean(OutboxEventService.class, NoopOutboxEventService::new)
            .withBean(WorkerIdGenerator.class, NoopWorkerIdGenerator::new)
            .withBean(OutboxDeliveryReader.class,
                    () -> key -> { throw new AssertionError("listener must not run before commit"); })
            .withBean(OutboxChannelPublisher.class,
                    () -> delivery -> { throw new AssertionError("listener must not run before commit"); });

    private final ApplicationContextRunner noOutboxRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    OrionAutoConfig.class,
                    OrionJpaStarterAutoConfig.class,
                    OrionJpaStarterDurablePublisherAutoConfig.class,
                    OrionJpaStarterDomainEventAutoConfig.class,
                    OrionJpaStarterSnapshotDispatchAutoConfig.class))
            .withBean(EventBus.class, () -> mock(EventBus.class))
            .withBean(InTransactionProjectionDispatcher.class, InTransactionProjectionDispatcher::new);

    @AfterEach
    void clearTransactionState() {
        TransactionSynchronizationManager.clear();
    }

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
    @DisplayName("U2：没有 Outbox snapshot capability 时不装配 durable 发布链")
    void durableOutboxChainBacksOffWithoutOutboxSnapshotCapability() {
        noOutboxRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(DurableEventPublisher.class);
            assertThat(context).doesNotHaveBean(DomainEventBatchProcessor.class);
            assertThat(context).doesNotHaveBean(DomainEventCollector.class);
            assertThat(context).doesNotHaveBean(EventPublisherListener.class);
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
    @DisplayName("U2：默认 committed publisher 在事务内立即拒绝 legacy typed signal")
    void defaultCommittedPublisherRejectsLegacyTypedSignalsBeforeAfterCommit() {
        durableRunner.run(context -> {
            assertThat(context).hasNotFailed();

            assertThatThrownBy(() -> context.getBean(TransactionCommittedEventPublisher.class)
                    .publishDomainEvents(this, List.of()))
                    .isInstanceOf(UnsupportedOperationException.class)
                    .hasMessageContaining("Legacy committed-event publishing is disabled in U2");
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

    @Test
    @DisplayName("U2：starter-JPA 装配真实 planner/durable publisher，core EventBus 惰性委派到它")
    void wiresDurablePublisherAfterCoreEventBusRegistration() {
        durableRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(DeliveryPlanner.class);
            assertThat(context).hasSingleBean(DurableEventPublisher.class);
            assertThat(context.getBean(DurableEventPublisher.class))
                    .isInstanceOf(DefaultDurableEventPublisher.class);

            beginTransaction();
            context.getBean(EventBus.class).publish(new DynamicLocalEvent());

            RecordingOutboxDeliveryWriter writer = context.getBean(RecordingOutboxDeliveryWriter.class);
            assertThat(writer.appended).singleElement().satisfies(delivery -> {
                assertThat(delivery.channel()).isEqualTo(Channel.LOCAL);
                assertThat(delivery.transportTarget()).isNull();
            });
        });
    }

    @Test
    @DisplayName("U2：未扫描的动态事件仍在 Outbox 写入前拒绝 LOCAL_FIRST 与无 broker DISTRIBUTED")
    void dynamicEventsCannotBypassU2DeliveryGates() {
        durableRunner.run(context -> {
            assertThat(context).hasNotFailed();
            beginTransaction();
            EventBus eventBus = context.getBean(EventBus.class);
            RecordingOutboxDeliveryWriter writer = context.getBean(RecordingOutboxDeliveryWriter.class);

            assertThatIllegalArgumentException()
                    .isThrownBy(() -> eventBus.publish(new DynamicLocalFirstEvent()))
                    .withMessageContaining("LOCAL_FIRST");
            assertThat(writer.appended).isEmpty();

            assertThatIllegalArgumentException()
                    .isThrownBy(() -> eventBus.publish(new DynamicDistributedEvent()))
                    .withMessageContaining("transportTarget");
            assertThat(writer.appended).isEmpty();
        });
    }

    @Test
    @DisplayName("U2：planner 的 DISTRIBUTED transport target 只来自唯一中性 broker")
    void plannerSnapshotsTheOnlyNeutralBrokerTarget() {
        durableRunner.withBean(EventBusImplementation.class, () -> new FakeNeutralBroker("neutral-kafka"))
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    OutboxDelivery delivery = context.getBean(DeliveryPlanner.class)
                            .plan(DomainEventDataSnapshot.from(new DynamicDistributedEvent()))
                            .getFirst();

                    assertThat(delivery.channel()).isEqualTo(Channel.DISTRIBUTED);
                    assertThat(delivery.transportTarget()).isEqualTo("neutral-kafka");
                });
    }

    @Test
    @DisplayName("U2：自定义 planner 也不能绕过无 broker 的 DISTRIBUTED 写入门禁")
    void customPlannerCannotWriteDistributedDeliveryWithoutNeutralBroker() {
        durableRunner.withBean(DeliveryPlanner.class, () -> event -> List.of(new OutboxDelivery(
                        event,
                        Channel.DISTRIBUTED,
                        "forged-target",
                        "forged.topic",
                        "forged-partition",
                        "forged.type",
                        1,
                        null)))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    beginTransaction();
                    RecordingOutboxDeliveryWriter writer = context.getBean(RecordingOutboxDeliveryWriter.class);

                    assertThatIllegalStateException()
                            .isThrownBy(() -> context.getBean(EventBus.class).publish(new DynamicDistributedEvent()))
                            .withMessageContaining("DISTRIBUTED")
                            .withMessageContaining("EventBusImplementation");
                    assertThat(writer.appended).isEmpty();
                });
    }

    private static void beginTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    private static final class RecordingOutboxDeliveryWriter implements OutboxDeliveryWriter {
        private final List<OutboxDelivery> appended = new ArrayList<>();

        @Override
        public void appendAll(List<OutboxDelivery> deliveries) {
            appended.addAll(deliveries);
        }
    }

    private static final class NoopOutboxEventService implements OutboxEventService {
        @Override public boolean claim(com.orion.event.core.delivery.OutboxDeliveryKey key, String workerId) { return false; }
        @Override public boolean claim(com.orion.event.core.delivery.OutboxDeliveryKey key, String workerId, Instant leaseExpiredBefore) { return false; }
        @Override public boolean markSucceed(com.orion.event.core.delivery.OutboxDeliveryKey key, String workerId) { return false; }
        @Override public boolean markFailed(com.orion.event.core.delivery.OutboxDeliveryKey key, String workerId, String errorMsg) { return false; }
        @Override public boolean markParked(com.orion.event.core.delivery.OutboxDeliveryKey key, String workerId, String reason) { return false; }
        @Override public int recoverStaleProcessing(String workerId) { return 0; }
    }

    private static final class NoopWorkerIdGenerator implements WorkerIdGenerator {
        @Override public String currentWorkerId() { return "test-worker"; }
        @Override public String currentHostname() { return "test-host"; }
    }

    private record FakeNeutralBroker(String type) implements EventBusImplementation {
        @Override public void publish(OutboxDelivery delivery) { }
    }

    @Published(delivery = Delivery.LOCAL)
    private static final class DynamicLocalEvent implements DomainEvent {
        @Override public String getId() { return "dynamic-local"; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "dynamic.distributed")
    @com.orion.event.core.registry.RegisteredEvent(type = "dynamic.distributed", version = 1)
    private static final class DynamicDistributedEvent implements DomainEvent {
        @Override public String getId() { return "dynamic-distributed"; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    @Published(delivery = Delivery.LOCAL_FIRST, topic = "dynamic.local-first")
    @com.orion.event.core.registry.RegisteredEvent(type = "dynamic.local-first", version = 1)
    private static final class DynamicLocalFirstEvent implements DomainEvent {
        @Override public String getId() { return "dynamic-local-first"; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }
}
