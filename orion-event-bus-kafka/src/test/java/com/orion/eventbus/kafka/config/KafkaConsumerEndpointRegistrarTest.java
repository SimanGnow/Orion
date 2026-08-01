package com.orion.eventbus.kafka.config;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.receive.EventTopicProvider;
import com.orion.eventbus.kafka.KafkaIntegrationEventListener;
import com.orion.eventbus.kafka.codec.KafkaIntegrationEventDeserializer;
import com.orion.eventbus.kafka.codec.KafkaReceivedEventDeserializer;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.ssl.DefaultSslBundleRegistry;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.boot.ssl.SslStoreBundle;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;

import java.util.Map;
import java.util.Set;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaConsumerEndpointRegistrarTest {

    @Test
    void subscriptionConstructorDependsOnNeutralTopicProvider() {
        assertThat(Arrays.stream(KafkaConsumerEndpointRegistrar.class.getConstructors())
                .map(java.lang.reflect.Constructor::getParameterTypes))
                .anySatisfy(parameters -> assertThat(parameters[1]).isEqualTo(EventTopicProvider.class));
    }

    @Test
    void createsOneManualImmediateContainerPerPrefixedTopic() {
        KafkaEventBusProperties properties = properties();
        TestingRegistrar registrar = new TestingRegistrar(
                consumerFactory(properties),
                () -> Set.of("orders", "payments"),
                listener(),
                properties);

        assertThat(registrar.getContainers()).hasSize(2);
        assertThat(registrar.getContainers())
                .allSatisfy(container -> {
                    assertThat(container.getContainerProperties().getAckMode())
                            .isEqualTo(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
                    assertThat(container.getContainerProperties().getGroupId()).isEqualTo("order-service");
                    assertThat(container.getContainerProperties().getMessageListener()).isSameAs(listenerInstance);
                });
        assertThat(registrar.getContainers())
                .flatExtracting(container -> Arrays.asList(container.getContainerProperties().getTopics()))
                .containsExactlyInAnyOrder("orion.orders", "orion.payments");
    }

    @Test
    void startAndStopControlEveryContainerIdempotently() {
        KafkaEventBusProperties properties = properties();
        TestingRegistrar registrar = new TestingRegistrar(
                consumerFactory(properties),
                () -> Set.of("orders", "payments"),
                listener(),
                properties);

        registrar.start();
        registrar.start();
        assertThat(registrar.started).hasValue(2);
        assertThat(registrar.isRunning()).isTrue();

        registrar.stop();
        registrar.stop();
        assertThat(registrar.stopped).hasValue(2);
        assertThat(registrar.isRunning()).isFalse();
    }

    @Test
    void consumerConfigurationDisablesAutoCommitAndUsesConfiguredGroup() {
        KafkaEventBusProperties properties = properties();
        StandardEnvironment environment = new StandardEnvironment();
        KafkaProperties springKafkaProperties = new KafkaProperties();
        springKafkaProperties.getProperties().put("security.protocol", "SASL_SSL");
        ConsumerFactory<String, String> factory =
                new KafkaConsumerAutoConfig().kafkaConsumerFactory(
                        properties, springKafkaProperties, environment, sslBundles(null));

        assertThat(factory.getConfigurationProperties())
                .containsEntry(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "broker:9092")
                .containsEntry(ConsumerConfig.GROUP_ID_CONFIG, "order-service")
                .containsEntry(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false)
                .containsEntry(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, false)
                .containsEntry(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest")
                .containsEntry("security.protocol", "SASL_SSL")
                .containsEntry(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class)
                .containsEntry(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    }

    @Test
    void springKafkaConsumerGroupIsUsedByContainersWhenOrionGroupIsMissing() {
        KafkaEventBusProperties properties = new KafkaEventBusProperties();
        properties.setBootstrapServers("broker:9092");
        KafkaProperties springKafkaProperties = new KafkaProperties();
        springKafkaProperties.getConsumer().setGroupId("spring-group");
        ConsumerFactory<String, String> factory = new KafkaConsumerAutoConfig()
                .kafkaConsumerFactory(properties, springKafkaProperties, new StandardEnvironment(), sslBundles(null));

        TestingRegistrar registrar =
                new TestingRegistrar(factory, () -> Set.of("orders"), listener(), properties);

        assertThat(registrar.getContainers().getFirst().getContainerProperties().getGroupId())
                .isEqualTo("spring-group");
    }

    @Test
    void springApplicationNameIsUsedByContainersWhenNoExplicitGroup() {
        KafkaEventBusProperties properties = new KafkaEventBusProperties();
        properties.setBootstrapServers("broker:9092");
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(
                new MapPropertySource("test", Map.of("spring.application.name", "app-service")));
        ConsumerFactory<String, String> factory = new KafkaConsumerAutoConfig()
                .kafkaConsumerFactory(properties, new KafkaProperties(), environment, sslBundles(null));

        TestingRegistrar registrar =
                new TestingRegistrar(factory, () -> Set.of("orders"), listener(), properties);

        assertThat(registrar.getContainers().getFirst().getContainerProperties().getGroupId())
                .isEqualTo("app-service");
    }

    @Test
    void userSpringAutoOffsetResetIsRespectedWhenOrionPropertyMissing() {
        KafkaEventBusProperties properties = properties();
        KafkaProperties springKafkaProperties = new KafkaProperties();
        springKafkaProperties.getConsumer().setAutoOffsetReset("latest");
        ConsumerFactory<String, String> factory = new KafkaConsumerAutoConfig()
                .kafkaConsumerFactory(properties, springKafkaProperties, new StandardEnvironment(), sslBundles(null));

        assertThat(factory.getConfigurationProperties())
                .containsEntry(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");
    }

    @Test
    void orionAutoOffsetResetOverridesSpringKafkaConfig() {
        KafkaEventBusProperties properties = properties();
        properties.setAutoOffsetReset("none");
        KafkaProperties springKafkaProperties = new KafkaProperties();
        springKafkaProperties.getConsumer().setAutoOffsetReset("latest");
        ConsumerFactory<String, String> factory = new KafkaConsumerAutoConfig()
                .kafkaConsumerFactory(properties, springKafkaProperties, new StandardEnvironment(), sslBundles(null));

        assertThat(factory.getConfigurationProperties())
                .containsEntry(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "none");
    }

    @Test
    void noErrorHandlerAttachedWhenAbsent() {
        KafkaEventBusProperties properties = properties();
        ConsumerFactory<String, String> factory = consumerFactory(properties);

        // K4：未提供 error handler -> 各容器不挂 CommonErrorHandler（回退 Spring Kafka 隐式默认，K3 IT 路径）。
        assertThat(new TestingRegistrar(factory, () -> Set.of("orders"), listener(), properties)
                .getContainers().getFirst().getCommonErrorHandler()).isNull();
    }

    @Test
    void errorHandlerAttachedToEveryContainerWhenProvided() {
        KafkaEventBusProperties properties = properties();
        ConsumerFactory<String, String> factory = consumerFactory(properties);
        CommonErrorHandler errorHandler = new DefaultErrorHandler();

        TestingRegistrar registrar = new TestingRegistrar(
                factory, () -> Set.of("orders", "payments"), listener(), properties, errorHandler);

        assertThat(registrar.getContainers())
                .allSatisfy(container -> assertThat(container.getCommonErrorHandler()).isSameAs(errorHandler));
    }

    @Test
    void containersWireApplicationEventPublisherAndObservation() {
        // 2.1-K6 D4 Path A：手工 new 的容器须由 registrar 接线 ApplicationEventPublisher（容器事件流向 context）
        // + ApplicationContext（使容器经 getBeanProvider 查 ObservationRegistry）+ setObservationEnabled(true)。
        KafkaEventBusProperties properties = properties();
        TestingRegistrar registrar = new TestingRegistrar(
                consumerFactory(properties), () -> Set.of("orders"), listener(), properties);
        org.springframework.context.ApplicationEventPublisher publisher = event -> { };
        registrar.setApplicationEventPublisher(publisher);
        registrar.setApplicationContext(new org.springframework.context.support.GenericApplicationContext());

        assertThat(registrar.getContainers())
                .allSatisfy(container -> {
                    assertThat(container.getApplicationEventPublisher())
                            .as("container wired with ApplicationEventPublisher (lifecycle/idle events flow to context)")
                            .isSameAs(publisher);
                    assertThat(container.getContainerProperties().isObservationEnabled())
                            .as("observation enabled (spring.kafka.listener metrics)")
                            .isTrue();
                });
    }

    @Test
    void configuredSslBundleIsResolvedThroughProvidedSslBundles() {
        KafkaEventBusProperties properties = properties();
        KafkaProperties springKafkaProperties = new KafkaProperties();
        springKafkaProperties.getSsl().setBundle("kafka-bundle");
        SslBundles registry = new DefaultSslBundleRegistry("kafka-bundle", SslBundle.of(SslStoreBundle.NONE));

        ConsumerFactory<String, String> factory = new KafkaConsumerAutoConfig()
                .kafkaConsumerFactory(properties, springKafkaProperties, new StandardEnvironment(), sslBundles(registry));

        assertThat(factory.getConfigurationProperties()).containsKey(SslBundle.class.getName());
    }

    private static KafkaIntegrationEventListener listenerInstance;

    private static KafkaIntegrationEventListener listener() {
        KafkaEventBusProperties properties = properties();
        NoOpCodec codec = new NoOpCodec();
        listenerInstance = new KafkaIntegrationEventListener(
                data -> { },
                topic -> null,
                new KafkaReceivedEventDeserializer(
                        codec, properties, new KafkaIntegrationEventDeserializer(codec)));
        return listenerInstance;
    }

    private static ConsumerFactory<String, String> consumerFactory(KafkaEventBusProperties properties) {
        return new KafkaConsumerAutoConfig()
                .kafkaConsumerFactory(properties, new KafkaProperties(), new StandardEnvironment(), sslBundles(null));
    }

    private static ObjectProvider<SslBundles> sslBundles(SslBundles bundles) {
        return new ObjectProvider<>() {
            @Override
            public SslBundles getObject() {
                if (bundles == null) {
                    throw new IllegalStateException("SslBundles 不可用");
                }
                return bundles;
            }

            @Override
            public SslBundles getObject(Object... args) {
                return getObject();
            }

            @Override
            public SslBundles getIfAvailable() {
                return bundles;
            }

            @Override
            public SslBundles getIfUnique() {
                return bundles;
            }
        };
    }

    private static KafkaEventBusProperties properties() {
        KafkaEventBusProperties properties = new KafkaEventBusProperties();
        properties.setBootstrapServers("broker:9092");
        properties.setConsumerGroup("order-service");
        properties.setTopicPrefix("orion.");
        return properties;
    }

    static final class TestingRegistrar extends KafkaConsumerEndpointRegistrar {
        final AtomicInteger started = new AtomicInteger();
        final AtomicInteger stopped = new AtomicInteger();

        TestingRegistrar(
                ConsumerFactory<String, String> consumerFactory,
                EventTopicProvider topicProvider,
                KafkaIntegrationEventListener listener,
                KafkaEventBusProperties properties) {
            super(consumerFactory, topicProvider, listener, properties);
        }

        TestingRegistrar(
                ConsumerFactory<String, String> consumerFactory,
                EventTopicProvider topicProvider,
                KafkaIntegrationEventListener listener,
                KafkaEventBusProperties properties,
                CommonErrorHandler errorHandler) {
            super(consumerFactory, topicProvider, listener, properties, errorHandler);
        }

        @Override
        protected void startContainer(ConcurrentMessageListenerContainer<String, String> container) {
            started.incrementAndGet();
        }

        @Override
        protected void stopContainer(ConcurrentMessageListenerContainer<String, String> container) {
            stopped.incrementAndGet();
        }
    }

    static final class NoOpCodec implements EventJsonCodec {
        @Override public String encode(Object event) { return ""; }
        @Override public <T> T decode(String json, Class<T> type) { return null; }
        @Override public Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion) {
            return null;
        }
    }
}
