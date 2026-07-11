package com.orion.eventbus.kafka.config;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.eventbus.kafka.KafkaIntegrationEventListener;
import com.orion.eventbus.kafka.codec.KafkaIntegrationEventDeserializer;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.ContainerProperties;

import java.util.Set;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaConsumerEndpointRegistrarTest {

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
                        properties, springKafkaProperties, environment);

        assertThat(factory.getConfigurationProperties())
                .containsEntry(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "broker:9092")
                .containsEntry(ConsumerConfig.GROUP_ID_CONFIG, "order-service")
                .containsEntry(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false)
                .containsEntry(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, false)
                .containsEntry("security.protocol", "SASL_SSL")
                .containsEntry(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class)
                .containsEntry(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    }

    private static KafkaIntegrationEventListener listenerInstance;

    private static KafkaIntegrationEventListener listener() {
        listenerInstance = new KafkaIntegrationEventListener(
                data -> { },
                topic -> null,
                new KafkaIntegrationEventDeserializer(new NoOpCodec()));
        return listenerInstance;
    }

    private static ConsumerFactory<String, String> consumerFactory(KafkaEventBusProperties properties) {
        return new KafkaConsumerAutoConfig()
                .kafkaConsumerFactory(properties, new KafkaProperties(), new StandardEnvironment());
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
                com.orion.event.core.integration.IntegrationEventTopicProvider topicProvider,
                KafkaIntegrationEventListener listener,
                KafkaEventBusProperties properties) {
            super(consumerFactory, topicProvider, listener, properties);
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
