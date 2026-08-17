package com.orion.it.event;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.api.domain.EntityId;
import com.orion.core.domain.AggregateRoot;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.DomainEventCollector;
import com.orion.core.event.domain.TransactionCommittedEventPublisher;
import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.DeliveryPlanner;
import com.orion.event.core.delivery.DomainEventDataSnapshot;
import com.orion.event.core.delivery.DurableEventPublisher;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.EventTopicProvider;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.transport.EventTransport;
import com.orion.eventbus.redis.RedisStreamPendingRecoveryScheduler;
import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import com.orion.eventbus.redis.config.RedisStreamConsumerAutoConfig;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import com.orion.eventbus.redis.codec.RedisReceivedEventDeserializer;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.it.fixture.RedisContainerFixture;
import com.orion.it.u2e2e.U2RedisDistributedEvent;
import com.orion.it.u2e2e.U6LocalFirstEvent;
import com.orion.jpa.config.OrionJpaAutoConfig;
import com.orion.jpa.repository.ReceivedEventJpaRepository;
import com.orion.outbox.core.port.OutboxDeliveryWriter;
import com.orion.outbox.jpa.config.OutboxJpaAutoConfig;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.spring.event.EventPublisherListener;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import com.orion.starter.autoconfigure.OrionAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterReceiptInvokerAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterDomainEventAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterDurablePublisherAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterLocalFirstCapabilityAutoConfig;
import com.orion.starter.jpa.OrionJpaStarterSnapshotDispatchAutoConfig;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.resps.StreamEntry;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * U2 因果链路验证：使用生产事务、快照、Redis 线路、回执和重试拓扑。
 *
 * <p>该上下文特意只导入 Redis 适配器。集成测试 classpath 同时包含 Kafka，供跨适配器守卫使用；
 * 如果这里采用宽范围自动发现，就会正确触发 ADR-0005 双 broker 守卫，而不是测试选定的 Redis 部署。</p>
 */
@SpringBootTest(classes = DistributedDomainEventOutboxIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "orion.jpa.domain-repository=com.orion.it.u2e2e.__no_domain_repositories__",
        "orion.event.scan-packages=com.orion.it.u2e2e",
        "orion.redis.stream.stream-key-prefix=u2:e2e:",
        "orion.redis.stream.consumer-group=u2-e2e-redis",
        "orion.redis.stream.recovery.scan-interval-ms=60000",
        "orion.redis.stream.recovery.min-idle-time-ms=1",
        "orion.outbox.scheduler.enabled=false"
})
class DistributedDomainEventOutboxIT {

    private static final String TOPIC = "u2.e2e.distributed";
    private static final String LOCAL_FIRST_TOPIC = "u6.e2e.local-first";
    private static final String MISMATCH_TOPIC = "u2.e2e.target-mismatch";
    private static final String CONSUMER_ID = "u2-e2e-redis";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Container
    static final GenericContainer<?> REDIS = RedisContainerFixture.newContainer();

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(RedisContainerFixture.REDIS_PORT));
    }

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            AopAutoConfiguration.class,
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class,
            RedisAutoConfiguration.class,
            OrionAutoConfig.class,
            OrionJpaAutoConfig.class,
            OutboxJpaAutoConfig.class,
            OrionJpaStarterAutoConfig.class,
            OrionJpaStarterReceiptInvokerAutoConfig.class,
            OrionJpaStarterLocalFirstCapabilityAutoConfig.class,
            OrionJpaStarterDurablePublisherAutoConfig.class,
            OrionJpaStarterDomainEventAutoConfig.class,
            OrionJpaStarterSnapshotDispatchAutoConfig.class,
            OrionEventBusRedisAutoConfig.class,
            RedisStreamConsumerAutoConfig.class
    })
    static class TestApplication {

        @Bean
        @Primary
        EventTopicProvider eventTopicProvider() {
            return () -> Set.of(TOPIC, LOCAL_FIRST_TOPIC);
        }

        @Bean
        LocalHandler localHandler() {
            return new LocalHandler();
        }

        @Bean
        SiblingServiceHandler siblingServiceHandler() {
            return new SiblingServiceHandler();
        }

        @Bean
        LocalFirstHandler localFirstHandler() {
            return new LocalFirstHandler();
        }
    }

    @Autowired
    private DomainEventCollector domainEventCollector;

    @Autowired
    private DurableEventPublisher durableEventPublisher;

    @Autowired
    private DeliveryPlanner deliveryPlanner;

    @Autowired
    private EventTransport distributedPublisher;

    @Autowired
    private OutboxDeliveryWriter outboxDeliveryWriter;

    @Autowired
    private OutboxEventRepository outboxRepository;

    @Autowired
    private ReceivedEventJpaRepository receivedEventRepository;

    @Autowired
    private TransactionCommittedEventPublisher committedEventPublisher;

    @Autowired
    private RedisStreamPendingRecoveryScheduler pendingRecoveryScheduler;

    @Autowired
    private RedisStreamProperties redisProperties;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private ReceiptAwareEventExecutor receiptExecutor;

    @Autowired
    private ReceivedEventHandlerInvoker receivedEventHandlerInvoker;

    @Autowired
    private RedisReceivedEventDeserializer redisDeserializer;

    @Autowired
    private LocalHandler localHandler;

    @Autowired
    private SiblingServiceHandler siblingServiceHandler;

    @Autowired
    private LocalFirstHandler localFirstHandler;

    private TransactionTemplate transactions;

    @BeforeEach
    void setUp() {
        transactions = new TransactionTemplate(transactionManager);
        clearState();
    }

    @AfterEach
    void tearDown() {
        clearState();
    }

    @Test
    void unannotatedAggregateEventKeepsLocalDeliveryEquivalentAfterCommit() {
        TestAggregate aggregate = new TestAggregate("aggregate-local-" + UUID.randomUUID());
        LocalAggregateEvent event = aggregate.raiseLocal();

        assertThat(applicationContext.getBeansOfType(EventPublisherListener.class)).hasSize(1);

        transactions.executeWithoutResult(status -> domainEventCollector.collectFrom(aggregate));

        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            OutboxEvent row = outboxRepository.findByEventIdAndChannel(event.getId(), Channel.LOCAL);
            assertThat(row).isNotNull();
            assertThat(row.getState()).isEqualTo(EventState.SUCCEED);
            assertThat(row.getTransportTarget()).isNull();
            assertThat(row.getTopic()).isNull();
            assertThat(localHandler.invocations()).isEqualTo(1);
        });
        assertThat(streamEntriesFor(event.getId(), TOPIC)).isEmpty();
    }

    @Test
    void rolledBackAggregateEventWritesNoSnapshotAndDoesNotInvokeTheLocalHandler() {
        TestAggregate aggregate = new TestAggregate("aggregate-rollback-" + UUID.randomUUID());
        LocalAggregateEvent event = aggregate.raiseLocal();

        transactions.executeWithoutResult(status -> {
            domainEventCollector.collectFrom(aggregate);
            status.setRollbackOnly();
        });

        assertThat(outboxRepository.findByEventIdAndChannel(event.getId(), Channel.LOCAL)).isNull();
        assertThat(localHandler.invocations()).isZero();
        assertThat(streamEntriesFor(event.getId(), TOPIC)).isEmpty();
    }

    @Test
    void publishedPureDomainEventTravelsThroughOutboxRedisCanonicalWireSiblingHandlerAndReceipt() {
        U2RedisDistributedEvent event = distributedEvent("accepted");

        transactions.executeWithoutResult(status ->
                durableEventPublisher.publish(event, DomainEventDataSnapshot.from(event)));

        Awaitility.await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            OutboxEvent row = outboxRepository.findByEventIdAndChannel(event.getId(), Channel.DISTRIBUTED);
            assertThat(row).isNotNull();
            assertThat(row.getState()).isEqualTo(EventState.SUCCEED);
            assertThat(row.getTransportTarget()).isEqualTo("redis");
            assertThat(row.getTopic()).isEqualTo(TOPIC);
            assertThat(siblingServiceHandler.successfulSideEffects()).isEqualTo(1);
            assertThat(siblingServiceHandler.lastStatus()).isEqualTo("accepted");
            assertThat(receivedEventRepository.existsByConsumerIdAndEventId(CONSUMER_ID, event.getId())).isTrue();
        });

        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            List<StreamEntry> entries = streamEntriesFor(event.getId(), TOPIC);
            assertThat(entries).singleElement().satisfies(entry -> {
                JsonObject envelope = JsonParser.parseString(
                        entry.getFields().values().iterator().next()).getAsJsonObject();
                assertThat(envelope.get("eventId").getAsString()).isEqualTo(event.getId());
                assertThat(envelope.get("eventType").getAsString()).isEqualTo("u2.e2e.distributed");
                assertThat(envelope.get("schemaVersion").getAsInt()).isEqualTo(1);
                assertThat(envelope.get("topic").getAsString()).isEqualTo(TOPIC);
                assertThat(envelope.get("partitionKey").getAsString()).isEqualTo(event.getArId());
                assertThat(envelope.getAsJsonObject("payload").get("status").getAsString())
                        .isEqualTo("accepted");
            });
        });
    }

    @Test
    void ordinaryBrokerRedeliveryCommitsOneReceiptAndOneSameConsumerSideEffect() {
        U2RedisDistributedEvent event = distributedEvent("retry-once");
        siblingServiceHandler.failNextAttempt();

        transactions.executeWithoutResult(status ->
                durableEventPublisher.publish(event, DomainEventDataSnapshot.from(event)));

        Awaitility.await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(siblingServiceHandler.attempts()).isGreaterThanOrEqualTo(1));
        assertThat(receivedEventRepository.existsByConsumerIdAndEventId(CONSUMER_ID, event.getId())).isFalse();

        Awaitility.await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            pendingRecoveryScheduler.runOnce();
            assertThat(siblingServiceHandler.successfulSideEffects()).isEqualTo(1);
            assertThat(siblingServiceHandler.attempts()).isGreaterThanOrEqualTo(2);
            assertThat(receivedEventRepository.existsByConsumerIdAndEventId(CONSUMER_ID, event.getId())).isTrue();
        });
    }

    @Test
    void storedTargetMismatchParksOnlyTheExactDistributedRowWithoutRedisIo() {
        U2RedisDistributedEvent event = distributedEvent("mismatch");
        OutboxDeliveryKey distributedKey = new OutboxDeliveryKey(event.getId(), Channel.DISTRIBUTED);
        OutboxDelivery localSibling = new OutboxDelivery(
                DomainEventDataSnapshot.from(event),
                Channel.LOCAL,
                null,
                null,
                event.getArId(),
                "u2.e2e.distributed",
                1,
                null);
        OutboxDelivery mismatchedDistributed = new OutboxDelivery(
                DomainEventDataSnapshot.from(event),
                Channel.DISTRIBUTED,
                "kafka",
                MISMATCH_TOPIC,
                event.getArId(),
                "u2.e2e.distributed",
                1,
                null);

        transactions.executeWithoutResult(status -> {
            // writer 接受已持久化的同事件兄弟行，以兼容恢复/迁移；这里手工构造
            // transport target 不匹配的组合，公开 planner 不会生成该错误目标。
            outboxDeliveryWriter.appendAll(List.of(localSibling, mismatchedDistributed));
            committedEventPublisher.publishDeliveries(this, List.of(distributedKey));
        });

        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            OutboxEvent parked = outboxRepository.findByEventIdAndChannel(event.getId(), Channel.DISTRIBUTED);
            OutboxEvent untouchedSibling = outboxRepository.findByEventIdAndChannel(event.getId(), Channel.LOCAL);
            assertThat(parked.getState()).isEqualTo(EventState.PARKED);
            assertThat(untouchedSibling.getState()).isEqualTo(EventState.INIT);
        });
        assertThat(streamEntriesFor(event.getId(), MISMATCH_TOPIC)).isEmpty();
    }

    @Test
    void localFirstWritesBothRowsAndSameConsumerExecutesOnceAcrossLocalAndRedis() {
        U6LocalFirstEvent event = localFirstEvent("accepted-once");

        transactions.executeWithoutResult(status ->
                durableEventPublisher.publish(event, DomainEventDataSnapshot.from(event)));

        Awaitility.await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            OutboxEvent local = outboxRepository.findByEventIdAndChannel(event.getId(), Channel.LOCAL);
            OutboxEvent distributed = outboxRepository.findByEventIdAndChannel(
                    event.getId(), Channel.DISTRIBUTED);
            assertThat(local).isNotNull();
            assertThat(distributed).isNotNull();
            assertThat(local.getOriginConsumerId()).isEqualTo(CONSUMER_ID);
            assertThat(distributed.getOriginConsumerId()).isEqualTo(CONSUMER_ID);
            assertThat(local.getState()).isEqualTo(EventState.SUCCEED);
            assertThat(distributed.getState()).isEqualTo(EventState.SUCCEED);
            assertThat(localFirstHandler.invocations()).isEqualTo(1);
            assertThat(localFirstHandler.lastStatus()).isEqualTo("accepted-once");
            assertThat(receivedEventRepository.existsByConsumerIdAndEventId(
                    CONSUMER_ID, event.getId())).isTrue();
        });

        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(streamEntriesFor(event.getId(), LOCAL_FIRST_TOPIC))
                        .singleElement()
                        .satisfies(entry -> {
                            JsonObject envelope = JsonParser.parseString(
                                    entry.getFields().values().iterator().next()).getAsJsonObject();
                            assertThat(envelope.get("originConsumerId").getAsString())
                                    .isEqualTo(CONSUMER_ID);
                            assertThat(envelope.getAsJsonObject("payload").get("status").getAsString())
                                    .isEqualTo("accepted-once");
                        }));
    }

    @Test
    void brokerFirstArrivalExecutesOnceThenLocalSiblingCompletesIndependently() {
        U6LocalFirstEvent event = localFirstEvent("broker-first");
        List<OutboxDelivery> plan = deliveryPlanner.plan(DomainEventDataSnapshot.from(event));
        OutboxDeliveryKey localKey = new OutboxDeliveryKey(event.getId(), Channel.LOCAL);
        OutboxDeliveryKey distributedKey = new OutboxDeliveryKey(
                event.getId(), Channel.DISTRIBUTED);

        transactions.executeWithoutResult(status -> {
            outboxDeliveryWriter.appendAll(plan);
            committedEventPublisher.publishDeliveries(this, List.of(distributedKey));
        });

        Awaitility.await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(outboxRepository.findByEventIdAndChannel(
                    event.getId(), Channel.DISTRIBUTED).getState()).isEqualTo(EventState.SUCCEED);
            assertThat(outboxRepository.findByEventIdAndChannel(
                    event.getId(), Channel.LOCAL).getState()).isEqualTo(EventState.INIT);
            assertThat(receivedEventRepository.existsByConsumerIdAndEventId(
                    CONSUMER_ID, event.getId())).isTrue();
            assertThat(localFirstHandler.invocations()).isEqualTo(1);
        });

        transactions.executeWithoutResult(status ->
                committedEventPublisher.publishDeliveries(this, List.of(localKey)));

        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(outboxRepository.findByEventIdAndChannel(
                    event.getId(), Channel.LOCAL).getState()).isEqualTo(EventState.SUCCEED);
            assertThat(localFirstHandler.invocations()).isEqualTo(1);
        });
    }

    @Test
    void localFailureRollsBackReceiptWhileRedisLegSucceedsAndStatesRemainIndependent() {
        U6LocalFirstEvent event = localFirstEvent("remote-fallback");
        localFirstHandler.failNextAttempt();

        transactions.executeWithoutResult(status ->
                durableEventPublisher.publish(event, DomainEventDataSnapshot.from(event)));

        Awaitility.await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            OutboxEvent local = outboxRepository.findByEventIdAndChannel(event.getId(), Channel.LOCAL);
            OutboxEvent distributed = outboxRepository.findByEventIdAndChannel(
                    event.getId(), Channel.DISTRIBUTED);
            assertThat(local.getState()).isEqualTo(EventState.FAILED);
            assertThat(local.getErrorMessage()).contains("test-induced local-first failure");
            assertThat(distributed.getState()).isEqualTo(EventState.SUCCEED);
            assertThat(localFirstHandler.attempts()).isEqualTo(2);
            assertThat(localFirstHandler.successfulInvocations()).isEqualTo(1);
            assertThat(receivedEventRepository.existsByConsumerIdAndEventId(
                    CONSUMER_ID, event.getId())).isTrue();
        });
    }

    @Test
    void matchingOriginWithoutReceiptStillExecutesAndSiblingConsumerHasItsOwnReceipt() {
        U6LocalFirstEvent event = localFirstEvent("identity-boundary");

        transactions.executeWithoutResult(status ->
                durableEventPublisher.publish(event, DomainEventDataSnapshot.from(event)));

        Awaitility.await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(outboxRepository.findByEventIdAndChannel(
                    event.getId(), Channel.DISTRIBUTED).getState()).isEqualTo(EventState.SUCCEED);
            assertThat(receivedEventRepository.existsByConsumerIdAndEventId(
                    CONSUMER_ID, event.getId())).isTrue();
        });

        StreamEntry wireEntry = requireSingleStreamEntry(event.getId(), LOCAL_FIRST_TOPIC);
        var envelope = redisDeserializer.deserialize(
                wireEntry.getFields().values().iterator().next(),
                redisProperties.buildStreamKey(LOCAL_FIRST_TOPIC),
                wireEntry.getID().toString());
        assertThat(envelope.originConsumerId()).isEqualTo(CONSUMER_ID);

        receivedEventRepository.deleteAll();
        localFirstHandler.reset();
        receivedEventHandlerInvoker.consume(envelope);

        assertThat(localFirstHandler.invocations()).isEqualTo(1);
        assertThat(receivedEventRepository.existsByConsumerIdAndEventId(
                CONSUMER_ID, event.getId())).isTrue();

        AtomicInteger siblingInvocations = new AtomicInteger();
        EventHandlerRegistry siblingRegistry = new EventHandlerRegistry();
        siblingRegistry.registerHandler(
                U6LocalFirstEvent.class,
                ignored -> siblingInvocations.incrementAndGet());
        ReceivedEventHandlerInvoker siblingInvoker = new ReceivedEventHandlerInvoker(
                receiptExecutor, siblingRegistry, "u6-sibling-redis");

        siblingInvoker.consume(envelope);
        siblingInvoker.consume(envelope);

        assertThat(siblingInvocations).hasValue(1);
        assertThat(receivedEventRepository.existsByConsumerIdAndEventId(
                "u6-sibling-redis", event.getId())).isTrue();
    }

    private U2RedisDistributedEvent distributedEvent(String status) {
        String eventId = "u2-e2e-" + UUID.randomUUID();
        return new U2RedisDistributedEvent(eventId, "aggregate-" + eventId, Instant.now(), status);
    }

    private U6LocalFirstEvent localFirstEvent(String status) {
        String eventId = "u6-local-first-" + UUID.randomUUID();
        return new U6LocalFirstEvent(
                eventId, "aggregate-" + eventId, Instant.now(), status);
    }

    private List<StreamEntry> streamEntries(String topic) {
        try (Jedis jedis = RedisContainerFixture.newClient(REDIS)) {
            return jedis.xrange(redisProperties.buildStreamKey(topic), "-", "+");
        }
    }

    /**
     * 在测试方法之间保持 Redis stream 及其 consumer group 存活。listener 容器注册 group 后删除 key，
     * 会使下一次接收变成 NOGROUP，从而测试一个人为构造的拓扑。
     */
    private List<StreamEntry> streamEntriesFor(String eventId, String topic) {
        return streamEntries(topic).stream()
                .filter(entry -> entry.getFields().values().stream().anyMatch(body -> hasEventId(body, eventId)))
                .toList();
    }

    private StreamEntry requireSingleStreamEntry(String eventId, String topic) {
        List<StreamEntry> entries = streamEntriesFor(eventId, topic);
        assertThat(entries).singleElement();
        return entries.getFirst();
    }

    private static boolean hasEventId(String body, String eventId) {
        try {
            JsonObject envelope = JsonParser.parseString(body).getAsJsonObject();
            return envelope.has("eventId") && eventId.equals(envelope.get("eventId").getAsString());
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void clearState() {
        if (outboxRepository != null) {
            outboxRepository.deleteAll();
        }
        if (receivedEventRepository != null) {
            receivedEventRepository.deleteAll();
        }
        if (localHandler != null) {
            localHandler.reset();
        }
        if (siblingServiceHandler != null) {
            siblingServiceHandler.reset();
        }
        if (localFirstHandler != null) {
            localFirstHandler.reset();
        }
    }

    private static final class TestAggregate extends AggregateRoot<TestId> {
        private TestAggregate(String id) {
            super(new TestId(id));
        }

        private LocalAggregateEvent raiseLocal() {
            LocalAggregateEvent event = new LocalAggregateEvent();
            raiseEvent(event);
            return event;
        }
    }

    /** 特意不添加注解：U2 默认规划只能创建 LOCAL 快照。 */
    private static final class LocalAggregateEvent extends DomainEvent {
    }

    private record TestId(String value) implements EntityId {
        @Override
        public String getValue() {
            return value;
        }
    }

    static final class LocalHandler implements DomainEventHandler<LocalAggregateEvent> {
        private final AtomicInteger invocations = new AtomicInteger();

        @Override
        public void handle(LocalAggregateEvent event) {
            invocations.incrementAndGet();
        }

        int invocations() {
            return invocations.get();
        }

        void reset() {
            invocations.set(0);
        }
    }

    static final class SiblingServiceHandler implements DomainEventHandler<U2RedisDistributedEvent> {
        private final AtomicInteger attempts = new AtomicInteger();
        private final AtomicInteger successfulSideEffects = new AtomicInteger();
        private final AtomicBoolean failNextAttempt = new AtomicBoolean();
        private final AtomicReference<String> lastStatus = new AtomicReference<>();

        @Override
        public void handle(U2RedisDistributedEvent event) {
            attempts.incrementAndGet();
            if (failNextAttempt.compareAndSet(true, false)) {
                throw new IllegalStateException("test-induced sibling failure");
            }
            successfulSideEffects.incrementAndGet();
            lastStatus.set(event.getStatus());
        }

        void failNextAttempt() {
            failNextAttempt.set(true);
        }

        int attempts() {
            return attempts.get();
        }

        int successfulSideEffects() {
            return successfulSideEffects.get();
        }

        String lastStatus() {
            return lastStatus.get();
        }

        void reset() {
            attempts.set(0);
            successfulSideEffects.set(0);
            failNextAttempt.set(false);
            lastStatus.set(null);
        }
    }

    static final class LocalFirstHandler implements DomainEventHandler<U6LocalFirstEvent> {
        private final AtomicInteger attempts = new AtomicInteger();
        private final AtomicInteger successfulInvocations = new AtomicInteger();
        private final AtomicBoolean failNextAttempt = new AtomicBoolean();
        private final AtomicReference<String> lastStatus = new AtomicReference<>();

        @Override
        public void handle(U6LocalFirstEvent event) {
            attempts.incrementAndGet();
            if (failNextAttempt.compareAndSet(true, false)) {
                throw new IllegalStateException("test-induced local-first failure");
            }
            successfulInvocations.incrementAndGet();
            lastStatus.set(event.getStatus());
        }

        int invocations() {
            return successfulInvocations.get();
        }

        int attempts() {
            return attempts.get();
        }

        int successfulInvocations() {
            return successfulInvocations.get();
        }

        String lastStatus() {
            return lastStatus.get();
        }

        void failNextAttempt() {
            failNextAttempt.set(true);
        }

        void reset() {
            attempts.set(0);
            successfulInvocations.set(0);
            failNextAttempt.set(false);
            lastStatus.set(null);
        }
    }
}
