package com.orion.starter.kafka;

import com.orion.api.annotation.Subscribe;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.eventbus.kafka.KafkaEventBus;
import com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K5 验收① Testcontainers：starter-kafka 聚合壳启动真 Kafka 容器，{@link KafkaEventBus} 注册为
 * {@link IntegrationEventBus}（抢先 NoOp）且 publish 经真 broker 落 topic（证非 NoOp）。
 *
 * <p>加载 starter-kafka 真实组合：{@link OrionAutoConfig}（starter-core，含 NoOp fallback）+
 * {@link OrionEventBusKafkaAutoConfig}（kafka bus，{@code @AutoConfigureBefore} 抢先 NoOp）+ Boot
 * {@link KafkaAutoConfiguration}（提供真 {@code KafkaTemplate}，读 {@code spring.kafka.bootstrap-servers}）。
 * publisher bootstrap 经 {@code KafkaBootstrapHarmonizer}（或显式 {@code spring.kafka.bootstrap-servers}）指向容器。
 *
 * <p><b>本测试在 starter-kafka 模块（redis-free）跑</b>--双 broker 守卫使或ion-integration-test（redis 在其
 * test classpath）不可用，故聚合壳模块自带 Testcontainers（与 starter-redis 不对称，guard 强制，验收文档记）。
 * mock KafkaTemplate 的「抢先 NoOp」由 {@code StarterKafkaCoreCompositionTest} 切片覆盖；本 IT 补「真 broker
 * publish 落 topic」端到端证。
 */
@Testcontainers
@DisplayName("2.1-K5 验收①：starter-kafka 真 Kafka 容器启动 + KafkaEventBus publish 落 topic")
class StarterKafkaBootIT {

    private static final String TOPIC = "k5.boot.publish";
    private static final DockerImageName KAFKA_IMAGE = DockerImageName.parse("apache/kafka-native:3.8.0");

    @Container
    static final KafkaContainer kafka = new KafkaContainer(KAFKA_IMAGE)
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    @BeforeAll
    static void createTopic() throws Exception {
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(TOPIC, 1, (short) 1)))
                    .all().get(15, TimeUnit.SECONDS);
        }
    }

    private ApplicationContextRunner runner() {
        // runner 在 @Test 内构造（容器已启动），避免静态字段初始化期取未启动容器 bootstrap。
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        OrionAutoConfig.class, OrionEventBusKafkaAutoConfig.class, KafkaAutoConfiguration.class))
                .withPropertyValues("spring.kafka.bootstrap-servers=" + kafka.getBootstrapServers());
    }

    @Test
    @DisplayName("KafkaEventBus 抢先 NoOp + publish 经真 broker 落 topic")
    void kafkaBusWinsNoOpAndPublishesToRealBroker() throws Exception {
        String eventId = "k5-boot-" + UUID.randomUUID();

        runner().run(context -> {
            assertThat(context).hasNotFailed();
            // 验收④：kafka bus 抢先 NoOp（真 broker 上下文）
            assertThat(context).hasSingleBean(IntegrationEventBus.class);
            assertThat(context.getBean(IntegrationEventBus.class)).isInstanceOf(KafkaEventBus.class);
            assertThat(context).doesNotHaveBean(com.orion.eventbus.inmemory.NoOpIntegrationEventBus.class);

            // 验收①：publish 经真 broker 落 topic（NoOp 会静默丢，此处证非 NoOp）
            KafkaEventBus bus = context.getBean(KafkaEventBus.class);
            CompletableFuture<String> future = bus.publish(new BootEventData(eventId));
            future.get(10, TimeUnit.SECONDS);
            assertThat(future).isCompleted();
            assertThat(future.join()).startsWith(TOPIC);

            // raw consumer poll 验证 record 落 topic（含 eventId）
            assertThat(consumeRecordContaining(eventId)).as("publish 的事件应落 topic %s", TOPIC).contains(eventId);
        });
    }

    /** 用独立 raw consumer 从头 poll，返回含 eventId 的首条 record value（15s 超时）。 */
    private String consumeRecordContaining(String eventId) {
        Map<String, Object> props = Map.of(
                org.apache.kafka.clients.consumer.ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                org.apache.kafka.clients.consumer.ConsumerConfig.GROUP_ID_CONFIG, "k5-boot-consumer-" + UUID.randomUUID(),
                org.apache.kafka.clients.consumer.ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                org.apache.kafka.clients.consumer.ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                org.apache.kafka.clients.consumer.ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                org.apache.kafka.clients.consumer.ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(TOPIC));
            long deadline = System.currentTimeMillis() + 15_000L;
            while (System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                for (ConsumerRecord<String, String> r : records) {
                    if (r.value() != null && r.value().contains(eventId)) {
                        return r.value();
                    }
                }
            }
        }
        return null;
    }

    // ---------- fixtures ----------

    /** @Subscribe 固定 topic（DefaultTopicResolver + legacy getTopic 均解析到 TOPIC）。 */
    @Subscribe(TOPIC)
    static class BootEvent extends IntegrationEvent {
    }

    /** 最小 IntegrationEventData：eventId 控制 partitionKey，payload 解析 topic。 */
    static class BootEventData implements IntegrationEventData<IntegrationEvent> {
        private final String eventId;
        private final BootEvent payload;
        private final Instant timestamp = Instant.now();

        BootEventData(String eventId) {
            this.eventId = eventId;
            this.payload = new BootEvent();
        }

        @Override public String getEventId() { return eventId; }
        @Override public IntegrationEvent getPayload() { return payload; }
        @Override public Instant getTimestamp() { return timestamp; }
        @Override public String getTopic() { return TOPIC; }
        @Override public Class<IntegrationEvent> getType() { return IntegrationEvent.class; }
    }
}
