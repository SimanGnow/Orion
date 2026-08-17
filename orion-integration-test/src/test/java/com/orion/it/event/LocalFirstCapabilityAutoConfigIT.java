package com.orion.it.event;

import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.EventProcessingStrategy;
import com.orion.event.core.delivery.LocalFirstDeliveryCapability;
import com.orion.event.core.delivery.DeliveryPlanner;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.DurableEventPublisher;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.domain.EventDispatcher;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.event.transport.EventTransport;
import com.orion.eventbus.inmemory.InMemoryEventBus;
import com.orion.it.u2capability.localfirst.U2LocalFirstEvent;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryWriter;
import com.orion.outbox.core.service.DefaultOutboxChannelPublisher;
import com.orion.spring.event.receive.TransactionalReceiptAwareEventExecutor;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterDurablePublisherAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterLocalFirstCapabilityAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterReceiptInvokerAutoConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class LocalFirstCapabilityAutoConfigIT {

    private final ApplicationContextRunner fullTopologyRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    OrionAutoConfig.class,
                    OrionJpaStarterAutoConfig.class,
                    OrionJpaStarterReceiptInvokerAutoConfig.class,
                    OrionJpaStarterLocalFirstCapabilityAutoConfig.class,
                    OrionJpaStarterDurablePublisherAutoConfig.class))
            .withBean(ReceivedEventRepository.class, NoOpReceivedEventRepository::new)
            .withBean(OutboxDeliveryWriter.class, RecordingOutboxDeliveryWriter::new);

    private final ApplicationContextRunner capabilityOnlyRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    OrionAutoConfig.class,
                    OrionJpaStarterLocalFirstCapabilityAutoConfig.class));

    private final ApplicationContextRunner completeTopologyRunner = fullTopologyRunner
            .withUserConfiguration(DefaultPublisherConfiguration.class);

    private final ApplicationContextRunner manualCompleteTopologyRunner = capabilityOnlyRunner
            .withUserConfiguration(ManualCompleteTopologyConfiguration.class)
            .withPropertyValues("orion.event.consumer-id=orders-consumer");

    @Test
    void starterJpaProvidesCanonicalCapabilityAutoConfiguration() {
        Optional<Class<?>> autoConfiguration = loadClass(
                "com.orion.starter.jpa.OrionJpaStarterLocalFirstCapabilityAutoConfig");

        assertThat(autoConfiguration)
                .as("starter-JPA LOCAL_FIRST capability auto-configuration")
                .isPresent();
        assertThat(Arrays.stream(autoConfiguration.orElseThrow().getDeclaredMethods())
                .map(Method::getName))
                .contains("localFirstDeliveryCapability");
    }

    @Test
    void canonicalCapabilityFailsClosedUnlessTheCompleteSharedTopologyIsProvable() {
        fullTopologyRunner
                .withPropertyValues("orion.event.consumer-id=orders-consumer")
                .run(context -> assertDisabled(context, "exactly one EventTransport", "found 0"));

        capabilityOnlyRunner
                .withBean(EventTransport.class, () -> new FakeEventTransport("redis"))
                .withPropertyValues("orion.event.consumer-id=orders-consumer")
                .run(context -> assertDisabled(context, "ReceivedEventRepository"));

        capabilityOnlyRunner
                .withBean(EventTransport.class, () -> new FakeEventTransport("redis"))
                .withBean(ReceivedEventRepository.class, NoOpReceivedEventRepository::new)
                .withPropertyValues("orion.event.consumer-id=orders-consumer")
                .run(context -> assertDisabled(context, "ReceiptAwareEventExecutor"));

        capabilityOnlyRunner
                .withBean("redisTransport", EventTransport.class,
                        () -> new FakeEventTransport("redis"))
                .withBean("kafkaTransport", EventTransport.class,
                        () -> new FakeEventTransport("kafka"))
                .run(context -> assertDisabled(context, "exactly one EventTransport", "found 2"));

        completeTopologyRunner
                .withBean(EventTransport.class, () -> new FakeEventTransport("redis"))
                .run(context -> assertDisabled(context, "exact consumerId"));

        capabilityOnlyRunner
                .withBean(EventTransport.class, () -> new FakeEventTransport("redis"))
                .withBean(ReceivedEventRepository.class, NoOpReceivedEventRepository::new)
                .withBean(ReceiptAwareEventExecutor.class,
                        () -> (envelope, consumerId, dispatch) -> dispatch.run())
                .withBean(ReceivedEventHandlerInvoker.class, () -> new ReceivedEventHandlerInvoker(
                        (envelope, consumerId, dispatch) -> dispatch.run(),
                        new EventHandlerRegistry(),
                        "orders-consumer"))
                .run(context -> assertDisabled(context, "same EventHandlerRegistry"));

        fullTopologyRunner
                .withBean(EventTransport.class, () -> new FakeEventTransport("redis"))
                .withBean(EventDispatcher.class, () -> (mode, event) -> { })
                .withPropertyValues("orion.event.consumer-id=orders-consumer")
                .run(context -> assertDisabled(context, "same EventHandlerRegistry"));

        completeTopologyRunner
                .withBean(EventTransport.class, () -> new FakeEventTransport("redis"))
                .withPropertyValues("orion.event.consumer-id=orders-consumer")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    LocalFirstDeliveryCapability capability = capability(context);
                    assertThat(capability.enabled()).isTrue();
                    assertThat(capability.requireConsumerId()).isEqualTo("orders-consumer");
                    assertThat(capability.disabledReason()).isNull();
                    assertThatCode(() -> assertThat(context.getBean(DeliveryPlanner.class)
                                    .plan(DomainEventDataSnapshot.from(new U2LocalFirstEvent())))
                                    .extracting(OutboxDelivery::originConsumerId)
                                    .containsExactly("orders-consumer", "orders-consumer"))
                            .doesNotThrowAnyException();
                    RecordingOutboxDeliveryWriter writer =
                            (RecordingOutboxDeliveryWriter) context.getBean(OutboxDeliveryWriter.class);
                    TransactionSynchronizationManager.setActualTransactionActive(true);
                    TransactionSynchronizationManager.initSynchronization();
                    try {
                        U2LocalFirstEvent event = new U2LocalFirstEvent();
                        assertThatCode(() -> context.getBean(DurableEventPublisher.class)
                                .publish(event, DomainEventDataSnapshot.from(event)))
                                .doesNotThrowAnyException();
                    } finally {
                        TransactionSynchronizationManager.clear();
                    }
                    assertThat(writer.deliveries).extracting(OutboxDelivery::originConsumerId)
                            .containsExactly("orders-consumer", "orders-consumer");
                });
    }

    @Test
    void canonicalCapabilityRejectsAnUnprovenOutboxPublisherPath() {
        fullTopologyRunner
                .withBean(EventTransport.class, () -> new FakeEventTransport("redis"))
                .withPropertyValues("orion.event.consumer-id=orders-consumer")
                .run(context -> assertDisabled(context, "OutboxChannelPublisher"));

        fullTopologyRunner
                .withBean(EventTransport.class, () -> new FakeEventTransport("redis"))
                .withBean(OutboxChannelPublisher.class, () -> delivery -> { })
                .withPropertyValues("orion.event.consumer-id=orders-consumer")
                .run(context -> assertDisabled(context, "DefaultOutboxChannelPublisher"));

        fullTopologyRunner
                .withBean(EventTransport.class, () -> new FakeEventTransport("redis"))
                .withUserConfiguration(MismatchedDispatcherPublisherConfiguration.class)
                .withPropertyValues("orion.event.consumer-id=orders-consumer")
                .run(context -> assertDisabled(context, "canonical local dispatcher"));

        fullTopologyRunner
                .withBean(EventTransport.class, () -> new FakeEventTransport("redis"))
                .withUserConfiguration(MismatchedReceiptExecutorPublisherConfiguration.class)
                .withPropertyValues("orion.event.consumer-id=orders-consumer")
                .run(context -> assertDisabled(
                        context, "canonical ReceiptAwareEventExecutor"));

        fullTopologyRunner
                .withBean(EventTransport.class, () -> new FakeEventTransport("redis"))
                .withUserConfiguration(MismatchedTransportPublisherConfiguration.class)
                .withPropertyValues("orion.event.consumer-id=orders-consumer")
                .run(context -> assertDisabled(context, "canonical EventTransport"));
    }

    @Test
    void canonicalCapabilityRejectsAmbiguousRepositoryAndExecutorCandidates() {
        manualCompleteTopologyRunner
                .withBean("secondRepository", ReceivedEventRepository.class,
                        NoOpReceivedEventRepository::new)
                .run(context -> assertDisabled(
                        context, "exactly one ReceivedEventRepository", "found 2"));

        manualCompleteTopologyRunner
                .withBean("secondReceiptExecutor", ReceiptAwareEventExecutor.class,
                        () -> (envelope, consumerId, dispatch) -> dispatch.run())
                .run(context -> assertDisabled(
                        context, "exactly one ReceiptAwareEventExecutor", "found 2"));
    }

    @Test
    void defaultLocalAndBrokerTopologyExposeTheSameReadOnlyRegistryIdentity() throws Exception {
        EventHandlerRegistry registry = new EventHandlerRegistry();
        EventHandlerInvoker localInvoker = new EventHandlerInvoker(registry);
        InMemoryEventBus localDispatcher = new InMemoryEventBus(localInvoker, directStrategies());
        ReceivedEventHandlerInvoker brokerInvoker = new ReceivedEventHandlerInvoker(
                (envelope, consumerId, dispatch) -> dispatch.run(), registry, "orders-consumer");

        Optional<Method> localInvokerIdentity = findIdentityMethod(EventHandlerInvoker.class);
        Optional<Method> localDispatcherIdentity = findIdentityMethod(InMemoryEventBus.class);
        Optional<Method> brokerInvokerIdentity = findIdentityMethod(ReceivedEventHandlerInvoker.class);

        assertThat(localInvokerIdentity).as("local invoker identity method").isPresent();
        assertThat(localDispatcherIdentity).as("local dispatcher identity method").isPresent();
        assertThat(brokerInvokerIdentity).as("broker invoker identity method").isPresent();

        Object expected = localInvokerIdentity.orElseThrow().invoke(localInvoker);
        assertThat(localDispatcherIdentity.orElseThrow().invoke(localDispatcher)).isSameAs(expected);
        assertThat(brokerInvokerIdentity.orElseThrow().invoke(brokerInvoker)).isSameAs(expected);
        assertThat(expected).isNotInstanceOf(java.util.Map.class);
    }

    @Test
    void defaultReceiptTopologyExposesOnlyOpaqueDependencyIdentities() throws Exception {
        ReceivedEventRepository repository = new NoOpReceivedEventRepository();
        TransactionalReceiptAwareEventExecutor receiptExecutor =
                new TransactionalReceiptAwareEventExecutor(repository);
        EventHandlerRegistry registry = new EventHandlerRegistry();
        ReceivedEventHandlerInvoker brokerInvoker = new ReceivedEventHandlerInvoker(
                receiptExecutor, registry, "orders-consumer");
        InMemoryEventBus localDispatcher = new InMemoryEventBus(
                new EventHandlerInvoker(registry), directStrategies());
        EventTransport transport = new FakeEventTransport("redis");
        DefaultOutboxChannelPublisher outboxPublisher = new DefaultOutboxChannelPublisher(
                localDispatcher, transport, receiptExecutor);

        assertIdentity(brokerInvoker, "receiptExecutorIdentity", receiptExecutor);
        assertIdentity(outboxPublisher, "localDispatcherIdentity", localDispatcher);
        assertIdentity(outboxPublisher, "receiptExecutorIdentity", receiptExecutor);
        assertIdentity(outboxPublisher, "distributedPublisherIdentity", transport);
    }

    private static void assertIdentity(Object target, String methodName, Object expected)
            throws Exception {
        Method method = target.getClass().getMethod(methodName);
        assertThat(method.invoke(target)).isSameAs(expected);
    }

    private static Optional<Method> findIdentityMethod(Class<?> type) {
        try {
            Method method = type.getMethod("handlerRegistryIdentity");
            return Optional.of(method);
        } catch (NoSuchMethodException ignored) {
            return Optional.empty();
        }
    }

    private static Optional<Class<?>> loadClass(String name) {
        try {
            return Optional.of(Class.forName(name));
        } catch (ClassNotFoundException ignored) {
            return Optional.empty();
        }
    }

    private static LocalFirstDeliveryCapability capability(
            org.springframework.context.ApplicationContext context) {
        return context.getBean(
                OrionJpaStarterLocalFirstCapabilityAutoConfig.CAPABILITY_BEAN_NAME,
                LocalFirstDeliveryCapability.class);
    }

    private static void assertDisabled(
            org.springframework.boot.test.context.assertj.AssertableApplicationContext context,
            String... reasonFragments) {
        assertThat(context).hasNotFailed();
        LocalFirstDeliveryCapability capability = capability(context);
        assertThat(capability.enabled()).isFalse();
        assertThat(capability.consumerId()).isNull();
        assertThat(capability.disabledReason()).contains(reasonFragments);
    }

    private static EnumMap<EventProcessingMode, EventProcessingStrategy> directStrategies() {
        EventProcessingStrategy direct = (events, chain) -> chain.accept(events);
        EnumMap<EventProcessingMode, EventProcessingStrategy> strategies =
                new EnumMap<>(EventProcessingMode.class);
        for (EventProcessingMode mode : EventProcessingMode.values()) {
            strategies.put(mode, direct);
        }
        return strategies;
    }

    private record FakeEventTransport(String transportTarget) implements EventTransport {
        @Override
        public void send(OutboxDelivery delivery) {
            throw new AssertionError("capability evaluation must not send events");
        }
    }

    private static final class NoOpReceivedEventRepository implements ReceivedEventRepository {
        @Override
        public void save(
                DomainEventEnvelope<? extends DomainEvent> eventData,
                String consumerId) {
            throw new AssertionError("capability evaluation must not persist receipts");
        }

        @Override
        public boolean exists(String consumerId, String eventId) {
            throw new AssertionError("capability evaluation must not query receipts");
        }
    }

    private static final class RecordingOutboxDeliveryWriter implements OutboxDeliveryWriter {
        private List<OutboxDelivery> deliveries = List.of();

        @Override
        public void appendAll(List<OutboxDelivery> deliveries) {
            this.deliveries = List.copyOf(deliveries);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class DefaultPublisherConfiguration {

        @Bean
        OutboxChannelPublisher defaultOutboxChannelPublisher(
                EventDispatcher eventDispatcher,
                EventTransport eventTransport,
                @Qualifier("receiptAwareEventExecutor")
                ReceiptAwareEventExecutor receiptExecutor) {
            return new DefaultOutboxChannelPublisher(
                    eventDispatcher, eventTransport, receiptExecutor);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class MismatchedDispatcherPublisherConfiguration {

        @Bean
        OutboxChannelPublisher mismatchedDispatcherOutboxChannelPublisher(
                EventTransport eventTransport,
                @Qualifier("receiptAwareEventExecutor")
                ReceiptAwareEventExecutor receiptExecutor) {
            return new DefaultOutboxChannelPublisher(
                    (mode, event) -> { }, eventTransport, receiptExecutor);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class MismatchedReceiptExecutorPublisherConfiguration {

        @Bean
        OutboxChannelPublisher mismatchedReceiptExecutorOutboxChannelPublisher(
                EventDispatcher eventDispatcher,
                EventTransport eventTransport) {
            return new DefaultOutboxChannelPublisher(
                    eventDispatcher,
                    eventTransport,
                    (envelope, consumerId, dispatch) -> dispatch.run());
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class MismatchedTransportPublisherConfiguration {

        @Bean
        OutboxChannelPublisher mismatchedTransportOutboxChannelPublisher(
                EventDispatcher eventDispatcher,
                @Qualifier("receiptAwareEventExecutor")
                ReceiptAwareEventExecutor receiptExecutor) {
            return new DefaultOutboxChannelPublisher(
                    eventDispatcher, new FakeEventTransport("redis"), receiptExecutor);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class ManualCompleteTopologyConfiguration {

        @Bean("topologyTransport")
        EventTransport topologyTransport() {
            return new FakeEventTransport("redis");
        }

        @Bean("topologyRepository")
        ReceivedEventRepository topologyRepository() {
            return new NoOpReceivedEventRepository();
        }

        @Bean("topologyReceiptExecutor")
        ReceiptAwareEventExecutor topologyReceiptExecutor(
                @Qualifier("topologyRepository") ReceivedEventRepository repository) {
            return new TransactionalReceiptAwareEventExecutor(repository);
        }

        @Bean
        ReceivedEventHandlerInvoker topologyBrokerInvoker(
                @Qualifier("topologyReceiptExecutor") ReceiptAwareEventExecutor receiptExecutor,
                EventHandlerRegistry registry) {
            return new ReceivedEventHandlerInvoker(
                    receiptExecutor, registry, "orders-consumer");
        }

        @Bean
        OutboxChannelPublisher topologyOutboxPublisher(
                EventDispatcher eventDispatcher,
                @Qualifier("topologyTransport") EventTransport transport,
                @Qualifier("topologyReceiptExecutor") ReceiptAwareEventExecutor receiptExecutor) {
            return new DefaultOutboxChannelPublisher(
                    eventDispatcher, transport, receiptExecutor);
        }
    }
}
