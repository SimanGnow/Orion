package com.orion.starter.kafka;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.transport.EventTransport;
import com.orion.eventbus.kafka.KafkaEventBus;
import com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class KafkaNeutralPublisherFidelityIT {

    private static final String LOGICAL_TOPIC = "neutral.fidelity";
    private static final String TOPIC_PREFIX = "u3.";
    private static final String PHYSICAL_TOPIC = TOPIC_PREFIX + LOGICAL_TOPIC;
    private static final Instant RAISED_AT = Instant.parse("2026-07-31T12:00:00Z");
    private static final DockerImageName KAFKA_IMAGE =
            DockerImageName.parse("apache/kafka-native:3.8.0");

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer(KAFKA_IMAGE)
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    @BeforeAll
    static void createTopic() throws Exception {
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(PHYSICAL_TOPIC, 1, (short) 1)))
                    .all().get(15, TimeUnit.SECONDS);
        }
    }

    @Test
    void productionAdapterWaitsForAckAndPublishesCanonicalRecordToRealKafka() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        OrionAutoConfig.class,
                        OrionEventBusKafkaAutoConfig.class,
                        KafkaAutoConfiguration.class))
                .withPropertyValues(
                        "spring.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers(),
                        "orion.kafka.topic-prefix=" + TOPIC_PREFIX);

        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(EventTransport.class);
            EventTransport eventTransport = context.getBean(EventTransport.class);
            assertThat(eventTransport).isInstanceOf(KafkaEventBus.class);

            KafkaFidelityEvent payload = new KafkaFidelityEvent(
                    "event-kafka-fidelity", "aggregate-kafka", RAISED_AT, "accepted");
            OutboxDelivery delivery = new OutboxDelivery(
                    new TestEventEnvelope(payload.getId(), payload, payload.getRaisedAt()),
                    Channel.DISTRIBUTED,
                    "kafka",
                    LOGICAL_TOPIC,
                    payload.getArId(),
                    "orders.kafka.published",
                    6,
                    "kafka-origin");

            eventTransport.send(delivery);

            ConsumerRecord<String, String> record = consumeRecord("event-kafka-fidelity");
            assertThat(record).isNotNull();
            assertThat(record.topic()).isEqualTo(PHYSICAL_TOPIC);
            assertThat(record.key()).isEqualTo("aggregate-kafka");
            assertThat(record.headers()).isEmpty();
            assertCanonicalEnvelope(JsonParser.parseString(record.value()).getAsJsonObject());
        });
    }

    private static ConsumerRecord<String, String> consumeRecord(String eventId) {
        Map<String, Object> properties = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "u3-neutral-consumer-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            consumer.subscribe(List.of(PHYSICAL_TOPIC));
            long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
            while (System.nanoTime() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                for (ConsumerRecord<String, String> record : records) {
                    if (record.value() != null && record.value().contains(eventId)) {
                        return record;
                    }
                }
            }
        }
        return null;
    }

    private static void assertCanonicalEnvelope(JsonObject root) {
        assertThat(root.get("eventId").getAsString()).isEqualTo("event-kafka-fidelity");
        assertThat(root.get("timestamp").getAsString()).isEqualTo(RAISED_AT.toString());
        assertThat(root.get("eventType").getAsString()).isEqualTo("orders.kafka.published");
        assertThat(root.get("schemaVersion").getAsInt()).isEqualTo(6);
        assertThat(root.get("topic").getAsString()).isEqualTo(LOGICAL_TOPIC);
        assertThat(root.get("partitionKey").getAsString()).isEqualTo("aggregate-kafka");
        assertThat(root.get("originConsumerId").getAsString()).isEqualTo("kafka-origin");
        assertThat(root.getAsJsonObject("payload").get("status").getAsString())
                .isEqualTo("accepted");
        assertThat(root.has("channel")).isFalse();
        assertThat(root.has("transportTarget")).isFalse();
    }

    private record KafkaFidelityEvent(String id, String arId, Instant raisedAt, String status)
            implements DomainEvent {
        @Override
        public String getId() {
            return id;
        }

        @Override
        public String getArId() {
            return arId;
        }

        @Override
        public Instant getRaisedAt() {
            return raisedAt;
        }

        @Override
        public Long getVersion() {
            return 1L;
        }
    }

    private record TestEventEnvelope(String eventId, DomainEvent payload, Instant timestamp)
            implements DomainEventEnvelope<DomainEvent> {
        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public DomainEvent getPayload() {
            return payload;
        }

        @Override
        public String getArId() {
            return payload.getArId();
        }

        @Override
        public Instant getTimestamp() {
            return timestamp;
        }
    }
}
