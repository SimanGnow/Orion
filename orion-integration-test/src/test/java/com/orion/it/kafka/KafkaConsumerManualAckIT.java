package com.orion.it.kafka;

import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.KafkaConsumerEndpointRegistrar;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import com.orion.it.fixture.KafkaContainerFixture;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.test.context.SpringBootTest;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = KafkaConsumerManualAckIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class KafkaConsumerManualAckIT {

    private static final String GROUP = "k3-manual-ack";
    private static final String SUCCESS_TOPIC = "k3.manual.success";
    private static final String FAILURE_TOPIC = "k3.manual.failure";
    private static final String DUPLICATE_TOPIC = "k3.manual.duplicate";
    private static final String PURE_TOPIC = "k3.manual.pure";
    private static final String PURE_EVENT_TYPE = "k3.manual.pure-domain";
    private static final Set<String> TOPICS = Set.of(SUCCESS_TOPIC, FAILURE_TOPIC, DUPLICATE_TOPIC, PURE_TOPIC);
    private static final EventJsonCodec ENVELOPE_CODEC = new GsonEventJsonCodec();

    @Container
    static final KafkaContainer KAFKA = KafkaContainerFixture.newContainer();

    static {
        KAFKA.start();
        createTopics();
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("orion.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("orion.kafka.consumer-group", () -> GROUP);
        // K4 review followup#2：error handler 默认 dlt-enabled=true；K3 IT 测「无 DLT、失败重投」语义，显式关闭。
        registry.add("orion.kafka.dlt-enabled", () -> false);
    }

    @SpringBootConfiguration
    @EnableConfigurationProperties(KafkaEventBusProperties.class)
    @ImportAutoConfiguration(KafkaConsumerAutoConfig.class)
    static class TestApp {

        @Bean
        EventJsonCodec eventJsonCodec() {
            DefaultEventTypeRegistry registry = new DefaultEventTypeRegistry();
            registry.register(PURE_EVENT_TYPE, 1, PureManualAckEvent.class);
            return new GsonEventJsonCodec(null, registry);
        }

        @Bean
        IntegrationEventTopicProvider topicProvider() {
            return () -> TOPICS;
        }

        @Bean
        IntegrationEventTypeResolver typeResolver() {
            return topic -> !PURE_TOPIC.equals(topic) && TOPICS.contains(topic) ? ManualAckEvent.class : null;
        }

        @Bean
        DuplicateRejectingRepository receivedEventRepository() {
            return new DuplicateRejectingRepository();
        }

        @Bean
        CountingHandler countingHandler() {
            return new CountingHandler();
        }

        @Bean
        PureCountingHandler pureCountingHandler() {
            return new PureCountingHandler();
        }

        @Bean
        ReceivedEventConsumer receivedEventConsumer(
                DuplicateRejectingRepository repository,
                CountingHandler handler,
                PureCountingHandler pureHandler) {
            ReceivedEventHandlerInvoker invoker = new ReceivedEventHandlerInvoker(
                    repository, new EventHandlerRegistry(), GROUP);
            invoker.registerHandler(handler);
            invoker.registerHandler(pureHandler);
            return envelope -> {
                if (envelope.payload() instanceof ManualAckEvent event) {
                    handler.recordAttempt(event.name);
                    if (handler.shouldFail(event.name)) {
                        throw new IllegalStateException("test-induced failure: " + event.name);
                    }
                }
                invoker.consume(envelope);
            };
        }
    }

    @Autowired
    private CountingHandler handler;

    @Autowired
    private PureCountingHandler pureHandler;

    @Autowired
    private KafkaConsumerEndpointRegistrar registrar;

    @Test
    void successCommitsOffsetAndDispatchesTypedHandler() throws Exception {
        String name = "success-" + UUID.randomUUID();
        RecordMetadata metadata = send(SUCCESS_TOPIC, envelope(new ManualAckEvent(name)));

        awaitSuccess(name, 1);
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(committedOffset(SUCCESS_TOPIC))
                        .isGreaterThan(metadata.offset()));
    }

    @Test
    void handlerFailureDoesNotAdvanceOffsetAndRecordIsRedelivered() throws Exception {
        String name = "failure-" + UUID.randomUUID();
        handler.fail(name);
        RecordMetadata metadata = send(FAILURE_TOPIC, envelope(new ManualAckEvent(name)));

        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(handler.attempts(name)).isGreaterThanOrEqualTo(1));
        registrar.stop();
        assertThat(committedOffset(FAILURE_TOPIC)).isLessThanOrEqualTo(metadata.offset());

        handler.recover(name);
        registrar.start();

        awaitSuccess(name, 1);
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(committedOffset(FAILURE_TOPIC))
                        .isGreaterThan(metadata.offset()));
        assertThat(handler.attempts(name)).isGreaterThanOrEqualTo(2);
    }

    @Test
    void duplicateEventIdForSameConsumerInvokesHandlerOnce() throws Exception {
        String name = "duplicate-" + UUID.randomUUID();
        String envelope = envelope(new ManualAckEvent(name));
        send(DUPLICATE_TOPIC, envelope);
        RecordMetadata second = send(DUPLICATE_TOPIC, envelope);

        awaitSuccess(name, 1);
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(committedOffset(DUPLICATE_TOPIC))
                        .isGreaterThan(second.offset()));
        assertThat(handler.successes(name)).isEqualTo(1);
    }

    @Test
    void rawHeaderlessCanonicalPureDomainEventCommitsOffset() throws Exception {
        String eventId = "pure-" + UUID.randomUUID();
        RecordMetadata metadata = send(PURE_TOPIC, canonicalEnvelope(eventId));

        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(pureHandler.successes(eventId)).isEqualTo(1));
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(committedOffset(PURE_TOPIC))
                        .isGreaterThan(metadata.offset()));
    }

    private static void createTopics() {
        Properties properties = new Properties();
        properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (AdminClient admin = AdminClient.create(properties)) {
            List<NewTopic> topics = TOPICS.stream()
                    .map(topic -> new NewTopic(topic, 1, (short) 1))
                    .toList();
            admin.createTopics(topics).all().get();
        } catch (Exception exception) {
            throw new IllegalStateException("无法创建 K3 Kafka 测试 topic", exception);
        }
    }

    private static RecordMetadata send(String topic, String envelope) throws Exception {
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        properties.put(ProducerConfig.ACKS_CONFIG, "all");
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(properties)) {
            return producer.send(new ProducerRecord<>(topic, "aggregate-1", envelope)).get();
        }
    }

    private static String envelope(ManualAckEvent event) {
        return "{\"eventId\":\"" + event.getId() + "\",\"timestamp\":\""
                + event.getRaisedAt() + "\",\"payload\":" + ENVELOPE_CODEC.encode(event) + "}";
    }

    private static String canonicalEnvelope(String eventId) {
        return "{\"eventId\":\"" + eventId + "\","
                + "\"timestamp\":\"2026-08-01T01:02:03Z\","
                + "\"eventType\":\"" + PURE_EVENT_TYPE + "\",\"schemaVersion\":1,"
                + "\"topic\":\"" + PURE_TOPIC + "\",\"partitionKey\":\"aggregate-1\","
                + "\"originConsumerId\":\"origin-A\","
                + "\"payload\":{\"id\":\"" + eventId + "\","
                + "\"raisedAt\":\"2026-08-01T01:02:03Z\"}}";
    }

    private static long committedOffset(String topic) throws Exception {
        Properties properties = new Properties();
        properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (AdminClient admin = AdminClient.create(properties)) {
            Map<TopicPartition, OffsetAndMetadata> offsets =
                    admin.listConsumerGroupOffsets(GROUP).partitionsToOffsetAndMetadata().get();
            OffsetAndMetadata offset = offsets.get(new TopicPartition(topic, 0));
            return offset == null ? -1L : offset.offset();
        }
    }

    private void awaitSuccess(String name, int expected) {
        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(handler.successes(name)).isEqualTo(expected));
    }

    static final class DuplicateRejectingRepository implements ReceivedEventRepository {
        private final Set<String> received = ConcurrentHashMap.newKeySet();

        @Override
        public void save(
                com.orion.api.event.data.EventData<? extends com.orion.api.event.DomainEvent> eventData,
                String consumerId) {
            if (!received.add(consumerId + "::" + eventData.getEventId())) {
                throw new DataIntegrityViolationException("duplicate received event");
            }
        }

        @Override
        public boolean exists(String consumerId, String eventId) {
            return received.contains(consumerId + "::" + eventId);
        }
    }

    static final class CountingHandler implements DomainEventHandler<ManualAckEvent> {
        private final Map<String, AtomicInteger> attempts = new ConcurrentHashMap<>();
        private final Map<String, AtomicInteger> successes = new ConcurrentHashMap<>();
        private final Set<String> failures = ConcurrentHashMap.newKeySet();

        void recordAttempt(String name) {
            attempts.computeIfAbsent(name, ignored -> new AtomicInteger()).incrementAndGet();
        }

        void fail(String name) {
            failures.add(name);
        }

        void recover(String name) {
            failures.remove(name);
        }

        boolean shouldFail(String name) {
            return failures.contains(name);
        }

        int attempts(String name) {
            return attempts.getOrDefault(name, new AtomicInteger()).get();
        }

        int successes(String name) {
            return successes.getOrDefault(name, new AtomicInteger()).get();
        }

        @Override
        public void handle(ManualAckEvent event) {
            successes.computeIfAbsent(event.name, ignored -> new AtomicInteger()).incrementAndGet();
        }
    }

    public static final class PureManualAckEvent implements com.orion.api.event.DomainEvent {
        private String id;
        private java.time.Instant raisedAt;

        public PureManualAckEvent() {
        }

        @Override public String getId() { return id; }
        @Override public java.time.Instant getRaisedAt() { return raisedAt; }
    }

    static final class PureCountingHandler implements DomainEventHandler<PureManualAckEvent> {
        private final Map<String, AtomicInteger> successes = new ConcurrentHashMap<>();

        @Override
        public void handle(PureManualAckEvent event) {
            successes.computeIfAbsent(event.getId(), ignored -> new AtomicInteger()).incrementAndGet();
        }

        int successes(String eventId) {
            return successes.getOrDefault(eventId, new AtomicInteger()).get();
        }
    }

    static final class ManualAckEvent extends IntegrationEvent {
        String name;

        ManualAckEvent() {
        }

        ManualAckEvent(String name) {
            this.name = name;
        }
    }
}
