package com.orion.it.projection;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.core.outbox.OutboxEventFactory;
import com.orion.event.bus.EventBus;
import com.orion.event.bus.EventBusImplementation;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.KafkaTopicAdminAutoConfig;
import com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig;
import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import com.orion.eventbus.redis.config.RedisStreamConsumerAutoConfig;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.config.OutboxJpaAutoConfig;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.projection.jpa.JpaProjectionCheckpointStore;
import com.orion.projection.jpa.ProjectionCheckpointEntity;
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.spring.starter.RedissonAutoConfigurationV2;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration;
import org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * C3a review followup #2 P1：生产 AutoConfig 链闭合证明。
 *
 * <p><b>不</b>手工提供 {@link ReceivedEventHandlerInvoker} /
 * {@link ProjectionCheckpointStore} / {@link AsyncProjectionRegistrar}——三者须经
 * {@code @EnableAutoConfiguration} + imports 自动发现：
 * {@code OrionJpaAutoConfig}→repo → {@code OrionJpaStarterAutoConfig}→invoker →
 * {@code OrionProjectionJpaAutoConfig}→store → {@code OrionProjectionAutoConfig}→registrar
 * （after 排序硬约束）。</p>
 *
 * <p>用户侧仅提供业务 {@link Projection} bean + outbox 链 mock（starter-jpa 旁路 outbox，
 * 本 IT 聚焦异步投影装配，非 outbox 语义）。</p>
 */
@SpringBootTest(
        classes = AsyncProjectionAutoConfigIT.TestApp.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "spring.main.web-application-type=none",
        "orion.event.consumer-id=async-proj-autoconfig",
        "orion.outbox.enabled=false",
        // example-bootstrap application.yaml 在 IT classpath 会泄漏 domain-repository=com.orion.example
        "orion.jpa.domain-repository=com.orion.it.projection.__no_domain_repos__"
})
@DisplayName("C3a：生产 AutoConfig 链 store→invoker→registrar→consume")
class AsyncProjectionAutoConfigIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Autowired
    ReceivedEventHandlerInvoker invoker;

    @Autowired
    ProjectionCheckpointStore checkpointStore;

    @Autowired
    AsyncProjectionRegistrar registrar;

    @Autowired
    RecordingProjection recordingProjection;

    @Autowired
    EntityManager entityManager;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Test
    @DisplayName("生产发现：JpaCheckpointStore + invoker + registrar 自动装配")
    void productionBeansAutoWired() {
        assertThat(checkpointStore).isInstanceOf(JpaProjectionCheckpointStore.class);
        assertThat(invoker).isNotNull();
        assertThat(registrar).isNotNull();
    }

    @Test
    @DisplayName("registrar 已注册：consume 具体事件实际派发 Projection 并写 checkpoint")
    void autoRegisteredProjection_consumeDispatchesAndCheckpoints() {
        TestDomainEvent payload = new TestDomainEvent();
        invoker.consume(envelope(payload, "autoconfig-topic", 0, 7L));

        assertThat(recordingProjection.received.get())
                .as("经生产 registrar 注册的 Projection 须被 consume 命中")
                .isSameAs(payload);

        List<ProjectionCheckpointEntity> rows = transactionTemplate.execute(status ->
                entityManager.createQuery(
                                "SELECT e FROM ProjectionCheckpointEntity e "
                                        + "WHERE e.projectionName = :name AND e.shard = :shard",
                                ProjectionCheckpointEntity.class)
                        .setParameter("name", "AutoConfigRecordingProjection")
                        .setParameter("shard", "kafka:autoconfig-topic:0")
                        .getResultList());
        assertThat(rows).as("JpaProjectionCheckpointStore 须落 checkpoint 行").hasSize(1);
        assertThat(rows.get(0).getLastProcessedPosition()).isEqualTo("7");
    }

    // --- TestApp：仅 fixture + outbox 旁路 mock；三关键 bean 禁止 @Bean ---

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            MongoAutoConfiguration.class,
            MongoDataAutoConfiguration.class,
            WebMvcAutoConfiguration.class,
            OrionEventBusKafkaAutoConfig.class,
            KafkaConsumerAutoConfig.class,
            KafkaTopicAdminAutoConfig.class,
            OrionEventBusRedisAutoConfig.class,
            RedisStreamConsumerAutoConfig.class,
            OutboxJpaAutoConfig.class,
            RedissonAutoConfigurationV2.class
    })
    static class TestApp {

        @Bean
        RecordingProjection recordingProjection() {
            return new RecordingProjection();
        }

        // starter-jpa outbox 链旁路（orion.outbox.enabled=false 仍会求值 DomainEventBatchProcessor 参数）
        @Bean
        OutboxEventRepository outboxEventRepository() {
            return mock(OutboxEventRepository.class);
        }

        @Bean
        OutboxEventFactory outboxEventFactory() {
            return mock(OutboxEventFactory.class);
        }

        @Bean
        OutboxEventService outboxEventService() {
            return mock(OutboxEventService.class);
        }

        @Bean
        WorkerIdGenerator workerIdGenerator() {
            return mock(WorkerIdGenerator.class);
        }

        @Bean
        EventBus eventBus() {
            return mock(EventBus.class);
        }

        /**
         * TestApp 有意排除真实 broker adapter；仍显式提供唯一中性能力，使
         * @Published(DISTRIBUTED) 夹具接受与生产相同的契约校验。
         */
        @Bean
        EventBusImplementation brokerCapability() {
            return new EventBusImplementation() {
                @Override
                public String type() {
                    return "async-projection-test-broker";
                }

                @Override
                public void publish(OutboxDelivery delivery) {
                    throw new AssertionError("AsyncProjectionAutoConfigIT must not publish broker records");
                }
            };
        }
    }

    @Published(delivery = Delivery.DISTRIBUTED, topic = "autoconfig-topic")
    @RegisteredEvent(type = "autoconfig-topic", version = 1)
    static class TestDomainEvent implements DomainEvent {
        private final String id = java.util.UUID.randomUUID().toString();
        @Override public String getId() { return id; }
        @Override public Instant getRaisedAt() { return Instant.EPOCH; }
    }

    static class RecordingProjection implements Projection<TestDomainEvent> {
        final AtomicReference<TestDomainEvent> received = new AtomicReference<>();

        @Override
        public void on(TestDomainEvent event) {
            received.set(event);
        }

        @Override
        public String projectionName() {
            return "AutoConfigRecordingProjection";
        }
    }

    private static ReceivedEventEnvelope<TestDomainEvent> envelope(
            TestDomainEvent payload, String topic, int partition, long offset) {
        return ReceivedEventEnvelope.canonical(
                payload.getId(), Instant.now(), TestDomainEvent.class.getName(), 1,
                topic, payload.getId(), null, payload,
                BrokerPosition.kafka(topic, partition, offset));
    }
}
