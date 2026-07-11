package com.orion.eventbus.kafka.config;

import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.eventbus.kafka.KafkaIntegrationEventListener;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.ContainerProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 按业务 topic 注册并管理 Kafka listener container。
 *
 * <p>每个 topic 独立容器，共享 consumer factory/listener；K4 可在统一创建点挂 error handler。
 */
public class KafkaConsumerEndpointRegistrar implements SmartLifecycle {

    private final List<ConcurrentMessageListenerContainer<String, String>> containers;
    private volatile boolean running;

    public KafkaConsumerEndpointRegistrar(
            ConsumerFactory<String, String> consumerFactory,
            IntegrationEventTopicProvider topicProvider,
            KafkaIntegrationEventListener listener,
            KafkaEventBusProperties properties) {
        ContainerProperties.AckMode ackMode = resolveAckMode(properties);
        List<ConcurrentMessageListenerContainer<String, String>> registered = new ArrayList<>();
        if (topicProvider.getTopics() != null) {
            topicProvider.getTopics().stream()
                    .filter(topic -> topic != null && !topic.isBlank())
                    .distinct()
                    .sorted()
                    .forEach(topic -> registered.add(createContainer(
                            consumerFactory, listener, properties, ackMode, topic)));
        }
        this.containers = Collections.unmodifiableList(registered);
    }

    public List<ConcurrentMessageListenerContainer<String, String>> getContainers() {
        return containers;
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        int started = 0;
        try {
            for (ConcurrentMessageListenerContainer<String, String> container : containers) {
                startContainer(container);
                started++;
            }
            running = true;
        } catch (RuntimeException startFailure) {
            for (int i = started - 1; i >= 0; i--) {
                stopContainer(containers.get(i));
            }
            throw startFailure;
        }
    }

    @Override
    public synchronized void stop() {
        if (!running) {
            return;
        }
        for (int i = containers.size() - 1; i >= 0; i--) {
            stopContainer(containers.get(i));
        }
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public boolean isAutoStartup() {
        return true;
    }

    protected void startContainer(ConcurrentMessageListenerContainer<String, String> container) {
        container.start();
    }

    protected void stopContainer(ConcurrentMessageListenerContainer<String, String> container) {
        container.stop();
    }

    private static ConcurrentMessageListenerContainer<String, String> createContainer(
            ConsumerFactory<String, String> consumerFactory,
            KafkaIntegrationEventListener listener,
            KafkaEventBusProperties properties,
            ContainerProperties.AckMode ackMode,
            String logicalTopic) {
        String topic = properties.buildTopic(logicalTopic);
        ContainerProperties containerProperties = new ContainerProperties(topic);
        containerProperties.setGroupId(properties.getConsumerGroupOrDefault());
        containerProperties.setAckMode(ackMode);
        containerProperties.setMessageListener(listener);

        ConcurrentMessageListenerContainer<String, String> container =
                new ConcurrentMessageListenerContainer<>(consumerFactory, containerProperties);
        container.setBeanName("orion-kafka-" + topic);
        return container;
    }

    private static ContainerProperties.AckMode resolveAckMode(KafkaEventBusProperties properties) {
        String configured = properties.getAckMode();
        ContainerProperties.AckMode ackMode;
        try {
            ackMode = ContainerProperties.AckMode.valueOf(
                    configured == null ? "" : configured.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("orion.kafka.ack-mode 必须为 MANUAL_IMMEDIATE", exception);
        }
        if (ackMode != ContainerProperties.AckMode.MANUAL_IMMEDIATE) {
            throw new IllegalArgumentException("orion.kafka.ack-mode 必须为 MANUAL_IMMEDIATE");
        }
        return ackMode;
    }
}
