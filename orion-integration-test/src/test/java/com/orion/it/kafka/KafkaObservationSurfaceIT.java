package com.orion.it.kafka;

import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import com.orion.it.fixture.KafkaContainerFixture;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.event.ConsumerStartedEvent;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.test.context.SpringBootTest;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K6 D4 Path A 端到端（事件面）：手工 new 的 {@code ConcurrentMessageListenerContainer} 经 registrar
 * {@code setApplicationEventPublisher} 接线后，容器启动发布 {@link ConsumerStartedEvent} 流向 Spring context。
 *
 * <p>timer（{@code spring.kafka.listener} 指标，需 micrometer-core）断言在 Fidelity IT（starter-kafka）覆盖。
 */
@SpringBootTest(classes = KafkaObservationSurfaceIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class KafkaObservationSurfaceIT {

    private static final String GROUP = "k6-observation";
    private static final String TOPIC = "k6.observation.event";
    private static final Set<String> TOPICS = Set.of(TOPIC);
    private static final EventJsonCodec ENVELOPE_CODEC = new GsonEventJsonCodec();

    @Container
    static final KafkaContainer KAFKA = KafkaContainerFixture.newContainer();

    static {
        KAFKA.start();
        createTopic();
    }

    private static void createTopic() {
        try (org.apache.kafka.clients.admin.AdminClient admin = org.apache.kafka.clients.admin.AdminClient.create(
                java.util.Map.of(org.apache.kafka.clients.admin.AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,
                        KAFKA.getBootstrapServers()))) {
            admin.createTopics(java.util.List.of(
                    new org.apache.kafka.clients.admin.NewTopic(TOPIC, 1, (short) 1))).all().get(15, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("orion.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("orion.kafka.consumer-group", () -> GROUP);
        registry.add("orion.kafka.dlt-enabled", () -> false);
    }

    @SpringBootConfiguration
    @EnableConfigurationProperties(KafkaEventBusProperties.class)
    @ImportAutoConfiguration(KafkaConsumerAutoConfig.class)
    static class TestApp {

        @Bean
        EventJsonCodec eventJsonCodec() {
            return new GsonEventJsonCodec();
        }

        @Bean
        IntegrationEventTopicProvider topicProvider() {
            return () -> TOPICS;
        }

        @Bean
        IntegrationEventTypeResolver typeResolver() {
            return topic -> TOPIC.equals(topic) ? ObsEvent.class : null;
        }

        @Bean
        ReceivedEventRepository receivedEventRepository() {
            return new NoopReceivedEventRepository();
        }

        @Bean
        IntegrationEventConsumer integrationEventConsumer() {
            return eventData -> { }; // no-op -- 本 IT 只验观测面事件，不验消费
        }

        @Bean
        ApplicationListener<ConsumerStartedEvent> consumerStartedListener() {
            return event -> started.set(true);
        }
    }

    private static final AtomicBoolean started = new AtomicBoolean(false);

    @Test
    void containerStartedEventFlowsToContextViaApplicationEventPublisher() {
        // registrar 自动启动（autoStartup=true）-> 容器启动 -> ConsumerStartedEvent 经 setApplicationEventPublisher 流向 context
        Awaitility.await()
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(started.get())
                        .as("ConsumerStartedEvent 应经 ApplicationEventPublisher 流向 context（Path A 事件面接线）")
                        .isTrue());
    }

    // ---------- fixtures ----------

    @com.orion.api.annotation.Subscribe(TOPIC)
    public static class ObsEvent extends com.orion.core.event.integration.IntegrationEvent {
    }

    /** no-op repo（本 IT 不验幂等，只验观测面事件）。 */
    static final class NoopReceivedEventRepository implements ReceivedEventRepository {
        @Override
        public void save(
                com.orion.api.event.data.EventData<? extends com.orion.api.event.DomainEvent> eventData,
                String consumerId) { }
        @Override
        public boolean exists(String consumerId, String eventId) { return false; }
    }
}
