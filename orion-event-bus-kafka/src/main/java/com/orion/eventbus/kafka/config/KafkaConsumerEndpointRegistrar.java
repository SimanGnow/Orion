package com.orion.eventbus.kafka.config;

import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.eventbus.kafka.KafkaIntegrationEventListener;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ApplicationEventPublisherAware;
import org.springframework.context.SmartLifecycle;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.ContainerProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 按业务 topic 注册并管理 Kafka listener container。
 *
 * <p>每个 topic 独立容器，共享 consumer factory/listener；K4 构造器接可选 {@link CommonErrorHandler}，
 * 非 null 时挂到每个容器接管未 commit 的失败（重试 -> DLT + {@code commitRecovered} 推进 offset）。
 */
public class KafkaConsumerEndpointRegistrar implements SmartLifecycle,
        ApplicationEventPublisherAware,
        ApplicationContextAware {

    private final List<ConcurrentMessageListenerContainer<String, String>> containers;
    private final CommonErrorHandler errorHandler;
    private volatile boolean running;
    private ApplicationEventPublisher applicationEventPublisher;
    private ApplicationContext applicationContext;

    public KafkaConsumerEndpointRegistrar(
            ConsumerFactory<String, String> consumerFactory,
            IntegrationEventTopicProvider topicProvider,
            KafkaIntegrationEventListener listener,
            KafkaEventBusProperties properties) {
        this(consumerFactory, topicProvider, listener, properties, null);
    }

    /**
     * K4 全参构造器：注入可选 {@link CommonErrorHandler}（{@code DefaultErrorHandler} + DLT recoverer）。
     * 非 null 时挂到每个容器接管未 commit 的失败（重试 -> DLT + {@code commitRecovered} 推进 offset）；
     * null 时容器回退 Spring Kafka 隐式默认（K3 IT 路径，无 {@code KafkaTemplate} -> 无 error handler bean）。
     */
    public KafkaConsumerEndpointRegistrar(
            ConsumerFactory<String, String> consumerFactory,
            IntegrationEventTopicProvider topicProvider,
            KafkaIntegrationEventListener listener,
            KafkaEventBusProperties properties,
            CommonErrorHandler errorHandler) {
        this.errorHandler = errorHandler;
        ContainerProperties.AckMode ackMode = resolveAckMode(properties);
        List<ConcurrentMessageListenerContainer<String, String>> registered = new ArrayList<>();
        if (topicProvider.getTopics() != null) {
            topicProvider.getTopics().stream()
                    .filter(topic -> topic != null && !topic.isBlank())
                    .distinct()
                    .sorted()
                    .forEach(topic -> registered.add(createContainer(
                            consumerFactory, listener, properties, ackMode, topic, errorHandler)));
        }
        this.containers = Collections.unmodifiableList(registered);
    }

    @Override
    public void setApplicationEventPublisher(
            ApplicationEventPublisher applicationEventPublisher) {
        this.applicationEventPublisher = applicationEventPublisher;
        wireObservationSurface();
    }

    @Override
    public void setApplicationContext(
            ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
        wireObservationSurface();
    }

    /**
     * 2.1-K6 D4 Path A：容器在构造期创建（早于 *Aware 注入），故在 setter 注入后回补接线。手工 new 的容器须显式接线
     * ApplicationEventPublisher（容器事件流向 context）+ ApplicationContext（使容器经 getApplicationContext().getBeanProvider
     * 查 ObservationRegistry，否则 NOOP）+ setObservationEnabled(true)（开 spring.kafka.listener observation）。
     */
    private void wireObservationSurface() {
        for (ConcurrentMessageListenerContainer<String, String> container : containers) {
            if (applicationEventPublisher != null) {
                container.setApplicationEventPublisher(applicationEventPublisher);
            }
            if (applicationContext != null) {
                container.setApplicationContext(applicationContext);
                container.getContainerProperties().setObservationEnabled(true);
            }
        }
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
            String logicalTopic,
            CommonErrorHandler errorHandler) {
        String topic = properties.buildTopic(logicalTopic);
        ContainerProperties containerProperties = new ContainerProperties(topic);
        containerProperties.setGroupId(resolveGroupId(consumerFactory, properties));
        containerProperties.setAckMode(ackMode);
        containerProperties.setMessageListener(listener);

        ConcurrentMessageListenerContainer<String, String> container =
                new ConcurrentMessageListenerContainer<>(consumerFactory, containerProperties);
        container.setBeanName("orion-kafka-" + topic);
        // K4：在 start 前挂 error handler（接管未 commit 的失败：重试 -> DLT + commitRecovered 推进 offset）。
        if (errorHandler != null) {
            container.setCommonErrorHandler(errorHandler);
        }
        return container;
    }

    /**
     * 容器 groupId 复用工厂已解析的 {@code group.id}（{@code KafkaConsumerAutoConfig.resolveConsumerGroup} 的完整链：
     * orion.kafka.consumer-group → spring.kafka.consumer.group-id → spring.application.name → default-service），
     * 而非二次调用短链 {@code getConsumerGroupOrDefault}。Spring Kafka 中非 null 的 {@code ContainerProperties.groupId}
     * 会覆盖工厂 {@code group.id}，两处解析分裂会让工厂的 spring.kafka/application-name 兜底成为死代码
     * （P2 review followup：消费组 split-brain）。
     */
    private static String resolveGroupId(
            ConsumerFactory<String, String> consumerFactory,
            KafkaEventBusProperties properties) {
        Object factoryGroup = consumerFactory.getConfigurationProperties()
                .get(ConsumerConfig.GROUP_ID_CONFIG);
        if (factoryGroup instanceof String group && !group.isBlank()) {
            return group;
        }
        return properties.getConsumerGroupOrDefault();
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
