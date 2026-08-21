package com.orion.it.event;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.DurableEventPublisher;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.EventTopicProvider;
import com.orion.event.core.receive.ReceivedEventConsumer;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.eventbus.kafka.KafkaEventBus;
import com.orion.eventbus.kafka.KafkaEventListener;
import com.orion.event.codec.gson.GsonEventJsonCodec;
import com.orion.eventbus.kafka.codec.KafkaReceivedEventDeserializer;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import com.orion.it.fixture.KafkaContainerFixture;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.it.u2e2e.U6LocalFirstEvent;
import com.orion.jpa.config.OrionJpaAutoConfig;
import com.orion.jpa.repository.ReceivedEventJpaRepository;
import com.orion.outbox.jpa.config.OutboxJpaAutoConfig;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterDomainEventAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterDurablePublisherAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterLocalFirstCapabilityAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterReceiptInvokerAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterSnapshotDispatchAutoConfig;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = KafkaLocalFirstFidelityIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "spring.main.web-application-type=none",
        "orion.jpa.domain-repository=com.orion.it.u2e2e.__no_domain_repositories__",
        "orion.event.scan-packages=com.orion.it.u2e2e",
        "orion.event.consumer-id=u6-e2e-kafka",
        "orion.kafka.consumer-group=u6-e2e-kafka",
        "orion.kafka.dlt-enabled=false",
        "orion.kafka.auto-offset-reset=earliest",
        "orion.outbox.scheduler.enabled=false"
})
class KafkaLocalFirstFidelityIT {

    private static final String LOCAL_FIRST_TOPIC = "u6.e2e.local-first";
    private static final String DISTRIBUTED_TOPIC = "u2.e2e.distributed";
    private static final String CONSUMER_ID = "u6-e2e-kafka";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Container
    static final KafkaContainer KAFKA = KafkaContainerFixture.newContainer();

    static {
        KAFKA.start();
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(
                            new NewTopic(LOCAL_FIRST_TOPIC, 1, (short) 1),
                            new NewTopic(DISTRIBUTED_TOPIC, 1, (short) 1)))
                    .all()
                    .get(15, TimeUnit.SECONDS);
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to provision LOCAL_FIRST Kafka topics", failure);
        }
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("orion.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @SpringBootConfiguration
    @EnableConfigurationProperties(KafkaEventBusProperties.class)
    @ImportAutoConfiguration({
            AopAutoConfiguration.class,
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class,
            KafkaAutoConfiguration.class,
            OrionAutoConfig.class,
            OrionJpaAutoConfig.class,
            OutboxJpaAutoConfig.class,
            OrionJpaStarterAutoConfig.class,
            OrionJpaStarterReceiptInvokerAutoConfig.class,
            OrionJpaStarterLocalFirstCapabilityAutoConfig.class,
            OrionJpaStarterDurablePublisherAutoConfig.class,
            OrionJpaStarterDomainEventAutoConfig.class,
            OrionJpaStarterSnapshotDispatchAutoConfig.class,
            KafkaConsumerAutoConfig.class
    })
    static class TestApplication {

        @Bean
        EventJsonCodec eventJsonCodec(EventTypeRegistry registry) {
            return new GsonEventJsonCodec(null, registry);
        }

        @Bean
        KafkaEventBus kafkaEventBus(
                KafkaTemplate<String, String> kafkaTemplate,
                KafkaEventBusProperties properties,
                EventJsonCodec codec) {
            return new KafkaEventBus(kafkaTemplate, properties, codec);
        }

        @Bean
        @Primary
        EventTopicProvider eventTopicProvider() {
            return () -> Set.of(LOCAL_FIRST_TOPIC, DISTRIBUTED_TOPIC);
        }

        @Bean
        KafkaLocalFirstHandler kafkaLocalFirstHandler() {
            return new KafkaLocalFirstHandler();
        }

        @Bean
        KafkaEnvelopeProbe kafkaEnvelopeProbe(
                ReceivedEventHandlerInvoker delegate,
                ReceivedEventJpaRepository receivedEvents) {
            return new KafkaEnvelopeProbe(delegate, receivedEvents);
        }

        @Bean
        KafkaEventListener kafkaEventListener(
                KafkaEnvelopeProbe probe,
                KafkaReceivedEventDeserializer deserializer) {
            return new KafkaEventListener(probe, deserializer);
        }
    }

    @Autowired
    private DurableEventPublisher publisher;

    @Autowired
    private OutboxEventRepository outboxEvents;

    @Autowired
    private ReceivedEventJpaRepository receivedEvents;

    @Autowired
    private KafkaLocalFirstHandler handler;

    @Autowired
    private KafkaEnvelopeProbe envelopeProbe;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void clearState() {
        outboxEvents.deleteAll();
        receivedEvents.deleteAll();
        handler.reset();
        envelopeProbe.reset();
    }

    @Test
    void localFirstRoundTripPreservesKafkaOriginAndExecutesSameConsumerOnce() {
        String eventId = "u6-kafka-" + UUID.randomUUID();
        U6LocalFirstEvent event = new U6LocalFirstEvent(
                eventId, "aggregate-" + eventId, Instant.now(), "kafka-fidelity");

        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                publisher.publish(event, DomainEventDataSnapshot.from(event)));

        Awaitility.await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            OutboxEvent local = outboxEvents.findByEventIdAndChannel(eventId, Channel.LOCAL);
            OutboxEvent distributed = outboxEvents.findByEventIdAndChannel(
                    eventId, Channel.DISTRIBUTED);
            assertThat(local).isNotNull();
            assertThat(distributed).isNotNull();
            assertThat(local.getState()).isEqualTo(EventState.SUCCEED);
            assertThat(distributed.getState()).isEqualTo(EventState.SUCCEED);
            assertThat(local.getOriginConsumerId()).isEqualTo(CONSUMER_ID);
            assertThat(distributed.getOriginConsumerId()).isEqualTo(CONSUMER_ID);
            assertThat(handler.invocations()).isEqualTo(1);
            assertThat(handler.lastStatus()).isEqualTo("kafka-fidelity");
            assertThat(receivedEvents.existsByConsumerIdAndEventId(CONSUMER_ID, eventId)).isTrue();
        });

        ConsumerRecord<String, String> record = requireRecord(eventId);
        JsonObject root = JsonParser.parseString(record.value()).getAsJsonObject();
        assertThat(record.key()).isEqualTo(event.getArId());
        assertThat(root.get("originConsumerId").getAsString()).isEqualTo(CONSUMER_ID);
        assertThat(root.get("eventType").getAsString()).isEqualTo(LOCAL_FIRST_TOPIC);
        assertThat(root.getAsJsonObject("payload").get("status").getAsString())
                .isEqualTo("kafka-fidelity");

        Awaitility.await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            ReceivedEventEnvelope<?> envelope = envelopeProbe.lastEnvelope();
            assertThat(envelope).isNotNull();
            assertThat(envelope.getEventId()).isEqualTo(eventId);
            assertThat(envelope.originConsumerId()).isEqualTo(CONSUMER_ID);
            assertThat(envelope.eventType()).isEqualTo(LOCAL_FIRST_TOPIC);
            assertThat(envelope.schemaVersion()).isEqualTo(1);
            assertThat(envelope.topic()).isEqualTo(LOCAL_FIRST_TOPIC);
            assertThat(envelope.partitionKey()).isEqualTo(event.getArId());
            assertThat(envelope.brokerPosition()).isEqualTo(new BrokerPosition(
                    "kafka:" + record.topic() + ":" + record.partition(),
                    Long.toString(record.offset()), BrokerPosition.Kind.KAFKA_OFFSET));
            assertThat(envelopeProbe.receiptVisibleBeforeReturn()).isTrue();
            assertThat(committedOffset()).isGreaterThan(record.offset());
        });
    }

    private static long committedOffset() {
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            Map<TopicPartition, OffsetAndMetadata> offsets = admin.listConsumerGroupOffsets(CONSUMER_ID)
                    .partitionsToOffsetAndMetadata().get(10, TimeUnit.SECONDS);
            OffsetAndMetadata offset = offsets.get(new TopicPartition(LOCAL_FIRST_TOPIC, 0));
            return offset == null ? -1 : offset.offset();
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to read LOCAL_FIRST Kafka offset", failure);
        }
    }

    private ConsumerRecord<String, String> requireRecord(String eventId) {
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "u6-kafka-probe-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName(),
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName()))) {
            consumer.subscribe(List.of(LOCAL_FIRST_TOPIC));
            long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
            while (System.nanoTime() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    JsonObject root = JsonParser.parseString(record.value()).getAsJsonObject();
                    if (eventId.equals(root.get("eventId").getAsString())) {
                        return record;
                    }
                }
            }
        }
        throw new AssertionError("Kafka record not found for eventId=" + eventId);
    }

    static final class KafkaLocalFirstHandler implements DomainEventHandler<U6LocalFirstEvent> {
        private final AtomicInteger invocations = new AtomicInteger();
        private final AtomicReference<String> lastStatus = new AtomicReference<>();

        @Override
        public void handle(U6LocalFirstEvent event) {
            invocations.incrementAndGet();
            lastStatus.set(event.getStatus());
        }

        int invocations() {
            return invocations.get();
        }

        String lastStatus() {
            return lastStatus.get();
        }

        void reset() {
            invocations.set(0);
            lastStatus.set(null);
        }
    }

    static final class KafkaEnvelopeProbe implements ReceivedEventConsumer {
        private final ReceivedEventHandlerInvoker delegate;
        private final ReceivedEventJpaRepository receivedEvents;
        private final AtomicReference<ReceivedEventEnvelope<?>> lastEnvelope =
                new AtomicReference<>();
        private final AtomicReference<Boolean> receiptVisibleBeforeReturn =
                new AtomicReference<>(false);

        KafkaEnvelopeProbe(
                ReceivedEventHandlerInvoker delegate,
                ReceivedEventJpaRepository receivedEvents) {
            this.delegate = delegate;
            this.receivedEvents = receivedEvents;
        }

        @Override
        public void consume(ReceivedEventEnvelope<? extends com.orion.api.event.DomainEvent> envelope) {
            lastEnvelope.set(envelope);
            delegate.consume(envelope);
            receiptVisibleBeforeReturn.set(
                    receivedEvents.existsByConsumerIdAndEventId(CONSUMER_ID, envelope.eventId()));
        }

        ReceivedEventEnvelope<?> lastEnvelope() {
            return lastEnvelope.get();
        }

        boolean receiptVisibleBeforeReturn() {
            return receiptVisibleBeforeReturn.get();
        }

        void reset() {
            lastEnvelope.set(null);
            receiptVisibleBeforeReturn.set(false);
        }
    }
}
