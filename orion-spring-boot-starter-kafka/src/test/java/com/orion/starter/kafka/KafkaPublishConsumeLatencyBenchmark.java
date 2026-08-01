package com.orion.starter.kafka;

import com.orion.api.annotation.Subscribe;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.IntegrationHandler;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;

import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.boot.test.context.SpringBootTest;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 2.1-K6 D6/GA-1 风格性能基线：publish -> consume 端到端时延 benchmark。
 *
 * <p>独立 {@code benchmark} profile 运行（{@code -Pbenchmark}），**不进默认回归/5x 门禁**。
 * 20 轮预热 + 100 轮度量，归档 p50/p99/max；Testcontainers 单 broker 本机 p99 参考 < 500ms，
 * 机器方差不作 CI 硬门禁。
 *
 * <p>本 benchmark 复用 {@link KafkaConsumerAutoConfig} + 真实 {@link IntegrationEventHandlerInvoker}（非手工 new），
 * 度量 publish（broker ack）-> handler 调用的端到端时延。
 */
@SpringBootTest(classes = KafkaPublishConsumeLatencyBenchmark.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "orion.kafka.consumer-group=k6-bench",
        "orion.kafka.dlt-enabled=false",
        "orion.kafka.auto-offset-reset=earliest"
})
class KafkaPublishConsumeLatencyBenchmark {

    private static final String TOPIC = "k6.bench";

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"))
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    static {
        KAFKA.start();
        try (org.apache.kafka.clients.admin.AdminClient admin = org.apache.kafka.clients.admin.AdminClient.create(
                java.util.Map.of(org.apache.kafka.clients.admin.AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,
                        KAFKA.getBootstrapServers()))) {
            admin.createTopics(java.util.List.of(
                    new org.apache.kafka.clients.admin.NewTopic(TOPIC, 1, (short) 1)))
                    .all().get(15, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @DynamicPropertySource
    static void kafka(DynamicPropertyRegistry registry) {
        registry.add("orion.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @SpringBootConfiguration
    @EnableConfigurationProperties(KafkaEventBusProperties.class)
    @ImportAutoConfiguration({
            org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration.class,
            com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig.class,
            KafkaConsumerAutoConfig.class
    })
    static class TestApp {
        @Bean EventJsonCodec eventJsonCodec() { return new GsonEventJsonCodec(); }
        @Bean IntegrationEventTopicProvider topicProvider() { return () -> java.util.Set.of(TOPIC); }
        @Bean IntegrationEventTypeResolver typeResolver() { return topic -> TOPIC.equals(topic) ? BenchEvent.class : null; }
        @Bean BenchHandler benchHandler() { return new BenchHandler(); }
        @Bean
        IntegrationEventHandlerInvoker integrationEventConsumer(
                com.orion.event.core.receive.ReceivedEventRepository repo, BenchHandler handler) {
            IntegrationEventHandlerInvoker invoker = new IntegrationEventHandlerInvoker(repo, "k6-bench");
            invoker.registerHandler(handler);
            return invoker;
        }
        @Bean
        com.orion.event.core.receive.ReceivedEventRepository receivedEventRepository() {
            return new NoopRepo();
        }
    }

    @Autowired private IntegrationEventBus eventBus;
    @Autowired private BenchHandler handler;

    @Test
    void publishConsumeLatencyBenchmark() throws Exception {
        int warmup = 20;
        int measure = 100;
        for (int i = 0; i < warmup; i++) {
            publishAndAwait();
        }
        long[] latencies = new long[measure];
        for (int i = 0; i < measure; i++) {
            latencies[i] = publishAndAwait();
        }
        java.util.Arrays.sort(latencies);
        long p50 = latencies[measure / 2];
        // nearest-rank p99：ceil(0.99*n)-1（n=100 -> idx 98），与 max(idx 99) 区分，
        // 避免 p99==max 的统计退化（原 latencies[(int)(n*0.99)] 对 n=100 取 idx 99 = max）。
        int p99Index = (int) Math.ceil(measure * 0.99) - 1;
        long p99 = latencies[Math.min(p99Index, measure - 1)];
        long max = latencies[measure - 1];
        System.out.println("BENCH_RESULT publish->consume latency (ms): p50=" + p50 + " p99=" + p99 + " max=" + max
                + " (warmup=" + warmup + ", measure=" + measure + ")");
    }

    /** publish 一事件，等 handler 调用，返回 publish->consume 时延（ms）。 */
    private long publishAndAwait() throws Exception {
        BenchEvent event = new BenchEvent();
        String id = event.getId();
        long start = System.nanoTime();
        eventBus.publish(new BenchEventData(id, event)).get(10, TimeUnit.SECONDS);
        // 等 handler 调用
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            Long t = handler.arrivalNano.remove(id);
            if (t != null) {
                return java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(t - start);
            }
            Thread.sleep(5);
        }
        throw new IllegalStateException("handler not invoked for " + id);
    }

    // ---------- fixtures ----------

    @Subscribe(TOPIC)
    public static class BenchEvent extends IntegrationEvent {
    }

    public static class BenchEventData implements IntegrationEventData<BenchEvent> {
        private final String eventId;
        private final BenchEvent payload;
        private final Instant timestamp = Instant.now();
        BenchEventData(String eventId, BenchEvent payload) { this.eventId = eventId; this.payload = payload; }
        @Override public String getEventId() { return eventId; }
        @Override public BenchEvent getPayload() { return payload; }
        @Override public Instant getTimestamp() { return timestamp; }
        @Override public String getTopic() { return TOPIC; }
        @Override public Class<BenchEvent> getType() { return BenchEvent.class; }
    }

    public static class BenchHandler implements IntegrationHandler<BenchEvent> {
        final ConcurrentHashMap<String, Long> arrivalNano = new ConcurrentHashMap<>();
        @Override public void handle(BenchEvent event) {
            arrivalNano.put(event.getId(), System.nanoTime());
        }
    }

    static final class NoopRepo implements com.orion.event.core.receive.ReceivedEventRepository {
        @Override public void save(
                com.orion.api.event.data.EventData<? extends com.orion.api.event.DomainEvent> eventData,
                String consumerId) { }
        @Override public boolean exists(String consumerId, String eventId) { return false; }
    }
}
