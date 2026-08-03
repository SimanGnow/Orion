package com.orion.it.cqrs.fidelity;

import com.orion.api.annotation.Published;
import com.orion.api.annotation.QueryHandler;
import com.orion.api.annotation.Subscribe;
import com.orion.api.command.Query;
import com.orion.api.domain.EntityId;
import com.orion.api.event.Delivery;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.application.RequestHandler;
import com.orion.core.application.mediator.IMediator;
import com.orion.core.application.mediator.impl.Mediator;
import com.orion.core.domain.AggregateRoot;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.DomainEventCollector;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.bus.DomainEventBus;
import com.orion.event.bus.EventBusImplementation;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.core.outbox.OutboxEventFactory;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.delivery.OutboxDeliveryKey;
import com.orion.event.core.receive.EventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.KafkaTopicAdminAutoConfig;
import com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig;
import com.orion.eventbus.redis.config.RedisStreamConsumerAutoConfig;
import com.orion.it.fixture.KafkaContainerFixture;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.OutboxDeliveryWriter;
import com.orion.outbox.core.service.DefaultOutboxChannelPublisher;
import com.orion.outbox.core.service.OutboxEventService;
import com.orion.outbox.jpa.config.OutboxJpaAutoConfig;
import com.orion.outbox.jpa.factory.JpaOutboxEventFactory;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.projection.LocalProjectionRegistrar;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionCheckpoint;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.projection.ProjectionDispatchPhase;
import com.orion.projection.jpa.JpaProjectionCheckpointStore;
import com.orion.projection.jpa.ProjectionCheckpointEntity;
import com.orion.query.mongo.MongoQueryBuilder;
import com.orion.query.mongo.MongoQueryExecutor;
import com.orion.spring.event.domain.DomainProjectionRegistrar;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.redisson.spring.starter.RedissonAutoConfigurationV2;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * C6b Fidelity：唯一测试类（C6a design D1/D6 冻结）。
 *
 * <p>过程：C2–C5 既有能力为<strong>事后回归</strong>（design §4.1）；mutation ≠ 业务 RED。</p>
 */
@SpringBootTest(classes = ProjectionFidelityIT.TestApp.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "spring.main.web-application-type=none",
        "orion.projection.enabled=true",
        "orion.event.consumer-id=c6b-fidelity",
        "orion.outbox.enabled=false",
        "orion.jpa.domain-repository=com.orion.it.cqrs.fidelity.__no_domain__",
        "orion.kafka.dlt-enabled=false",
        "orion.kafka.max-attempts=5",
        "orion.kafka.retry-interval-ms=50",
        "orion.kafka.auto-offset-reset=earliest"
})
@DisplayName("C6b：ProjectionFidelityIT（S1–S10）")
class ProjectionFidelityIT {

    static final String ASYNC_TOPIC = "c6b.fidelity.async";
    static final String MONGO_TOPIC = "c6b.fidelity.mongo";
    static final String ORDER_TOPIC = "c6b.fidelity.order";
    /** S7 专用：与主 TestApp consumer 隔离的停-投-续 topic/group */
    static final String RESUME_TOPIC = "c6b.fidelity.resume";
    static final String RESUME_GROUP = "c6b-fidelity-resume";
    static final String RESUME_SHARD_0 = "kafka:" + RESUME_TOPIC + ":0";
    static final String RESUME_SHARD_1 = "kafka:" + RESUME_TOPIC + ":1";
    static final String GROUP = "c6b-fidelity";
    static final String MONGO_COLL = "c6b_fidelity_mongo";
    static final int ORDER_PARTITIONS = 3;
    static final int RESUME_PARTITIONS = 2;
    static final EventJsonCodec CODEC = new GsonEventJsonCodec();

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Container
    static final KafkaContainer KAFKA = KafkaContainerFixture.newContainer();

    @Container
    static final MongoDBContainer MONGO = new MongoDBContainer(DockerImageName.parse("mongo:7.0"));

    static {
        KAFKA.start();
        MONGO.start();
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(
                    new NewTopic(ASYNC_TOPIC, 2, (short) 1),
                    new NewTopic(MONGO_TOPIC, 1, (short) 1),
                    new NewTopic(ORDER_TOPIC, ORDER_PARTITIONS, (short) 1),
                    new NewTopic(RESUME_TOPIC, RESUME_PARTITIONS, (short) 1)
            )).all().get(20, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("orion.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("orion.kafka.consumer-group", () -> GROUP);
        registry.add("spring.data.mongodb.uri", MONGO::getReplicaSetUrl);
    }

    @Autowired IntegrationEventHandlerInvoker invoker;
    @Autowired ProjectionCheckpointStore checkpointStore;
    @Autowired AsyncProjectionRegistrar asyncRegistrar;
    @Autowired DomainProjectionRegistrar domainProjectionRegistrar;
    @Autowired InTransactionProjectionDispatcher inTransactionDispatcher;
    @Autowired DomainEventCollector domainEventCollector;
    @Autowired IMediator mediator;
    @Autowired FidelityWriteRepository writeRepo;
    @Autowired FidelityReadRepository readRepo;
    @Autowired EntityManager entityManager;
    @Autowired TransactionTemplate tx;
    @Autowired CommandService commandService;
    @Autowired ReceivedEventRepository receivedEventRepository;
    @Autowired MongoTemplate mongoTemplate;
    @Autowired MongoQueryExecutor mongoQueryExecutor;
    @Autowired FidelityCounters counters;
    @Autowired LocalProjectionRegistrar localProjectionRegistrar;

    @BeforeEach
    void clean() {
        counters.reset();
        readRepo.deleteAll();
        writeRepo.deleteAll();
        mongoTemplate.dropCollection(MONGO_COLL);
        tx.executeWithoutResult(s -> {
            entityManager.createQuery("DELETE FROM ProjectionCheckpointEntity").executeUpdate();
        });
    }

    // ── S10 契约 ───────────────────────────────────────────

    @Test
    @Order(1)
    @DisplayName("S10：Projection SPI 无 rebuild 方法")
    void s10_noRebuildOnProjectionSpi() {
        for (Class<?> type : List.of(
                Projection.class,
                com.orion.projection.ProjectionStore.class,
                ProjectionCheckpointStore.class,
                com.orion.projection.ProjectionCheckpoint.class)) {
            Optional<Method> rebuild = Arrays.stream(type.getMethods())
                    .filter(m -> m.getName().equals("rebuild"))
                    .findFirst();
            assertThat(rebuild).as("%s 不得有 rebuild", type.getSimpleName()).isEmpty();
        }
        assertThat(asyncRegistrar).isNotNull();
        assertThat(invoker).isNotNull();
        // 生产 JpaProjectionCheckpointStore 经 AutoConfig 创建；S5 可经 BPP 包装注入首次 checkpoint 失败
        ProjectionCheckpointStore underlying = checkpointStore instanceof CheckpointBoomStore boom
                ? boom.delegate() : checkpointStore;
        assertThat(underlying).isInstanceOf(JpaProjectionCheckpointStore.class);
    }

    // ── S1–S3 同步 ─────────────────────────────────────────

    @Test
    @Order(2)
    @DisplayName("S1：IN_TRANSACTION 成功 → QueryHandler 立即读回")
    void s1_inTransaction_success_queryHandlerSeesImmediately() {
        counters.phase.set(ProjectionDispatchPhase.IN_TRANSACTION);
        String eventId = commandService.doWork("s1-" + UUID.randomUUID());
        assertThat(writeRepo.count()).isEqualTo(1);
        assertThat(counters.inTxEntered.get()).isEqualTo(1);
        @SuppressWarnings("unchecked")
        Optional<String> seen = (Optional<String>) mediator.send(new FidelityReadQuery(eventId));
        assertThat(seen).contains(eventId);
        assertThat(readRepo.count()).isEqualTo(1);
    }

    @Test
    @Order(3)
    @DisplayName("S2：IN_TRANSACTION 投影失败 → 写/读模型均无脏写")
    void s2_inTransaction_failure_noDirtyWrite() {
        counters.phase.set(ProjectionDispatchPhase.IN_TRANSACTION);
        counters.boom.set(true);
        assertThatThrownBy(() -> commandService.doWork("s2-" + UUID.randomUUID()))
                .hasStackTraceContaining("fidelity boom");
        assertThat(counters.inTxEntered.get()).isEqualTo(1);
        assertThat(writeRepo.count()).isZero();
        assertThat(readRepo.count()).isZero();
    }

    @Test
    @Order(4)
    @DisplayName("S3：AFTER_COMMIT 成功读回 + boom 写模型存活（throw 计数=1）")
    void s3_afterCommit_success_and_boom() {
        counters.phase.set(ProjectionDispatchPhase.AFTER_COMMIT);
        counters.boom.set(false);

        // 半边①：成功 → QueryHandler 读回
        String okId = commandService.doWork("s3-ok-" + UUID.randomUUID());
        assertThat(writeRepo.count()).as("写模型已提交").isEqualTo(1);
        Awaitility.await().atMost(Duration.ofSeconds(8)).pollInterval(Duration.ofMillis(50))
                .untilAsserted(() -> {
                    assertThat(counters.afterCommitEntered.get()).as("AFTER_COMMIT 投影须进入").isEqualTo(1);
                    @SuppressWarnings("unchecked")
                    Optional<String> seen = (Optional<String>) mediator.send(new FidelityReadQuery(okId));
                    assertThat(seen).as("AFTER_COMMIT 成功：QueryHandler 读回").contains(okId);
                });
        assertThat(readRepo.count()).isGreaterThanOrEqualTo(1);
        assertThat(counters.boomThrowEntered.get()).isZero();

        // 半边②：boom → 写模型存活、读模型无该 event、throw 计数=1
        counters.afterCommitEntered.set(0);
        counters.boomThrowEntered.set(0);
        counters.boom.set(true);
        long writeBefore = writeRepo.count();
        String boomId = commandService.doWork("s3-boom-" + UUID.randomUUID());
        assertThat(writeRepo.count()).as("boom 后写模型仍提交").isEqualTo(writeBefore + 1);
        Awaitility.await().atMost(Duration.ofSeconds(8)).pollInterval(Duration.ofMillis(50))
                .untilAsserted(() -> {
                    assertThat(counters.afterCommitEntered.get()).isEqualTo(1);
                    assertThat(counters.boomThrowEntered.get()).as("须进入 boom throw 恰好一次").isEqualTo(1);
                });
        @SuppressWarnings("unchecked")
        Optional<String> boomSeen = (Optional<String>) mediator.send(new FidelityReadQuery(boomId));
        assertThat(boomSeen).as("boom：读模型无该 event").isEmpty();
        assertThat(writeRepo.count()).as("写模型仍存活").isEqualTo(writeBefore + 1);
    }

    // ── S4 / S6 异步 JPA ───────────────────────────────────

    @Test
    @Order(5)
    @DisplayName("S4：Kafka → 生产 invoker → JPA 读模型 → QueryHandler + checkpoint")
    void s4_kafka_to_queryHandler_and_checkpoint() throws Exception {
        FidelityAsyncEvent e = new FidelityAsyncEvent("ar-s4-" + UUID.randomUUID(), "OK");
        produce(ASYNC_TOPIC, e.getArId(), e);
        Awaitility.await().atMost(Duration.ofSeconds(25)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> {
                    @SuppressWarnings("unchecked")
                    Optional<String> seen = (Optional<String>) mediator.send(new FidelityReadQuery(e.getId()));
                    assertThat(seen).contains(e.getId());
                });
        assertThat(checkpointCount("FidelityAsyncJpa", "kafka:" + ASYNC_TOPIC + ":")).isGreaterThanOrEqualTo(1);
    }

    @Test
    @Order(6)
    @DisplayName("S6：同 event 二次 Kafka 投递 → Projection.on 仅 1 次")
    void s6_idempotent_sameEvent_once() throws Exception {
        counters.asyncJpaOnCount.set(0);
        FidelityAsyncEvent e = new FidelityAsyncEvent("ar-s6-" + UUID.randomUUID(), "IDEM");
        RecordMetadata first = produce(ASYNC_TOPIC, e.getArId(), e);
        Awaitility.await().atMost(Duration.ofSeconds(25)).untilAsserted(() ->
                assertThat(counters.asyncJpaOnCount.get()).isEqualTo(1));
        // 同 payload 再发一条（同 event id）；须等 group offset 越过第二条，禁止固定 sleep
        RecordMetadata second = produce(ASYNC_TOPIC, e.getArId(), e);
        Awaitility.await().atMost(Duration.ofSeconds(25)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(committedOffset(ASYNC_TOPIC, GROUP, second.partition()))
                        .as("consumer-group offset 须越过第二条 record")
                        .isGreaterThan(second.offset()));
        assertThat(counters.asyncJpaOnCount.get()).as("幂等后 on 仍 1").isEqualTo(1);
        assertThat(receivedEventRepository.exists(invoker.getConsumerId(), e.getId())).isTrue();
        assertThat(first.topic()).isEqualTo(ASYNC_TOPIC);
    }

    // ── S5 Mongo 真重投 ────────────────────────────────────

    @Test
    @Order(7)
    @DisplayName("S5：Mongo upsert 后 checkpoint 失败 → 不 ACK → 同 offset 重投 + position 精确")
    void s5_mongo_checkpointBoom_redelivery_sameOffset() throws Exception {
        counters.armMongoCheckpointBoom();
        counters.mongoOnCount.set(0);
        FidelityMongoEvent e = new FidelityMongoEvent("ar-mongo-" + UUID.randomUUID(), "FINAL");
        RecordMetadata md = produce(MONGO_TOPIC, e.getArId(), e);
        String shard = "kafka:" + MONGO_TOPIC + ":" + md.partition();
        String expectedPosition = Long.toString(md.offset());

        // 步 1–4：首次 checkpoint 抛错后，在允许第二次 checkpoint 前断言 JPA 回滚
        assertThat(counters.firstCheckpointBoomLatch.await(25, TimeUnit.SECONDS))
                .as("首次 ProjectionCheckpointStore#checkpoint 须失败").isTrue();
        assertThat(counters.checkpointBoomEntered.get()).isEqualTo(1);
        assertThat(receivedEventRepository.exists(invoker.getConsumerId(), e.getId()))
                .as("首次失败后 received_event 须回滚").isFalse();
        assertThat(checkpointCount("FidelityMongo", shard)).as("首次失败后 JPA checkpoint 无行").isZero();
        assertThat(mongoTemplate.count(
                        org.springframework.data.mongodb.core.query.Query.query(
                                Criteria.where("_id").is(e.getArId())),
                        MONGO_COLL))
                .as("Mongo upsert 可已落库（异构非 JPA 事务）").isEqualTo(1);

        // 放行第二次 checkpoint → 容器同 offset 重投收敛
        counters.allowSecondCheckpointLatch.countDown();

        Awaitility.await().atMost(Duration.ofSeconds(40)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> {
                    assertThat(counters.mongoOnCount.get()).as("重投后 on≥2（同 record 两次 on）")
                            .isGreaterThanOrEqualTo(2);
                    assertThat(receivedEventRepository.exists(invoker.getConsumerId(), e.getId()))
                            .as("received_event 最终存在").isTrue();
                    assertThat(checkpointPosition("FidelityMongo", shard))
                            .as("checkpoint position 精确等于该 record offset")
                            .isEqualTo(expectedPosition);
                    assertThat(mongoTemplate.count(
                                    org.springframework.data.mongodb.core.query.Query.query(
                                            Criteria.where("_id").is(e.getArId())),
                                    MONGO_COLL))
                            .as("Mongo 单文档").isEqualTo(1);
                });
        @SuppressWarnings("unchecked")
        Optional<String> status = (Optional<String>) mediator.send(new FidelityMongoQuery(e.getArId()));
        assertThat(status).contains("FINAL");
        assertThat(md.topic()).isEqualTo(MONGO_TOPIC);
    }

    // ── S8 保序 ────────────────────────────────────────────

    @Test
    @Order(8)
    @DisplayName("S8：同 arId 三事件精确序 + 单 partition")
    void s8_partitionKey_exactOrder() throws Exception {
        counters.orderIds.clear();
        String arId = "ar-ord-" + UUID.randomUUID();
        FidelityOrderEvent e1 = new FidelityOrderEvent(arId, 1);
        FidelityOrderEvent e2 = new FidelityOrderEvent(arId, 2);
        FidelityOrderEvent e3 = new FidelityOrderEvent(arId, 3);
        produce(ORDER_TOPIC, arId, e1);
        produce(ORDER_TOPIC, arId, e2);
        produce(ORDER_TOPIC, arId, e3);
        Awaitility.await().atMost(Duration.ofSeconds(25)).untilAsserted(() ->
                assertThat(counters.orderIds).isEqualTo(List.of(e1.getId(), e2.getId(), e3.getId())));
        PartitionProbe probe = partitionsOfKey(ORDER_TOPIC, arId, 3);
        assertThat(probe.matched).isEqualTo(3);
        assertThat(probe.partitions).hasSize(1);
    }

    // ── S7 停-投-续（双 ctx，对齐 ResumeIT / design D5） ───

    @Test
    @Order(9)
    @DisplayName("S7：停-投-续 p0/p1 backlog；波①不重投影；checkpoint/broker offset 精确")
    void s7_stopPublishResume_multiPartition() throws Exception {
        ResumeEvent wave1P0 = new ResumeEvent("wave1-p0-" + UUID.randomUUID());
        ResumeEvent wave1P1 = new ResumeEvent("wave1-p1-" + UUID.randomUUID());
        ResumeEvent downP0 = new ResumeEvent("down-p0-" + UUID.randomUUID());
        ResumeEvent downP1 = new ResumeEvent("down-p1-" + UUID.randomUUID());

        RecordMetadata md1p0;
        RecordMetadata md1p1;
        long offsetAfterWave1P0;
        long offsetAfterWave1P1;

        // 波①：ctx1 运行中消费者 + 显式 partition
        try (ConfigurableApplicationContext ctx1 = startResumeApp()) {
            assertThat(ctx1.getBean(AsyncProjectionRegistrar.class)).isNotNull();
            ResumeProjection projection = ctx1.getBean(ResumeProjection.class);

            md1p0 = produceToPartition(RESUME_TOPIC, 0, wave1P0);
            md1p1 = produceToPartition(RESUME_TOPIC, 1, wave1P1);
            assertThat(md1p0.partition()).isEqualTo(0);
            assertThat(md1p1.partition()).isEqualTo(1);

            Awaitility.await().atMost(Duration.ofSeconds(25)).pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        assertThat(projection.count(wave1P0.getId())).as("波① p0").isEqualTo(1);
                        assertThat(projection.count(wave1P1.getId())).as("波① p1").isEqualTo(1);
                        assertThat(checkpointShards(ctx1, "FidelityResume"))
                                .containsExactlyInAnyOrder(RESUME_SHARD_0, RESUME_SHARD_1);
                        assertThat(checkpointPosition(ctx1, "FidelityResume", RESUME_SHARD_0))
                                .isEqualTo(Long.toString(md1p0.offset()));
                        assertThat(checkpointPosition(ctx1, "FidelityResume", RESUME_SHARD_1))
                                .isEqualTo(Long.toString(md1p1.offset()));
                    });

            Awaitility.await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        assertThat(committedOffset(RESUME_TOPIC, RESUME_GROUP, 0))
                                .isGreaterThan(md1p0.offset());
                        assertThat(committedOffset(RESUME_TOPIC, RESUME_GROUP, 1))
                                .isGreaterThan(md1p1.offset());
                    });
            offsetAfterWave1P0 = committedOffset(RESUME_TOPIC, RESUME_GROUP, 0);
            offsetAfterWave1P1 = committedOffset(RESUME_TOPIC, RESUME_GROUP, 1);
        }
        // 停：ctx1 已关闭，消费者停

        // 投：停机窗口写 backlog（ctx2 尚未创建）
        RecordMetadata mdDown0 = produceToPartition(RESUME_TOPIC, 0, downP0);
        RecordMetadata mdDown1 = produceToPartition(RESUME_TOPIC, 1, downP1);
        assertThat(mdDown0.offset()).as("停机期 p0 在波① 之后").isGreaterThanOrEqualTo(offsetAfterWave1P0);
        assertThat(mdDown1.offset()).as("停机期 p1 在波① 之后").isGreaterThanOrEqualTo(offsetAfterWave1P1);

        // 续：ctx2 从已提交 offset 消费 backlog
        try (ConfigurableApplicationContext ctx2 = startResumeApp()) {
            ResumeProjection projection = ctx2.getBean(ResumeProjection.class);
            Awaitility.await().atMost(Duration.ofSeconds(25)).pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        assertThat(projection.count(wave1P0.getId()))
                                .as("波① p0 续后不得再投影").isZero();
                        assertThat(projection.count(wave1P1.getId()))
                                .as("波① p1 续后不得再投影").isZero();
                        assertThat(projection.count(downP0.getId()))
                                .as("停机期 p0 须投影一次").isEqualTo(1);
                        assertThat(projection.count(downP1.getId()))
                                .as("停机期 p1 须投影一次").isEqualTo(1);
                        assertThat(checkpointShards(ctx2, "FidelityResume"))
                                .containsExactlyInAnyOrder(RESUME_SHARD_0, RESUME_SHARD_1);
                        assertThat(checkpointPosition(ctx2, "FidelityResume", RESUME_SHARD_0))
                                .isEqualTo(Long.toString(mdDown0.offset()));
                        assertThat(checkpointPosition(ctx2, "FidelityResume", RESUME_SHARD_1))
                                .isEqualTo(Long.toString(mdDown1.offset()));
                    });

            Awaitility.await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        assertThat(committedOffset(RESUME_TOPIC, RESUME_GROUP, 0))
                                .as("group offset p0 越过停机期").isGreaterThan(mdDown0.offset());
                        assertThat(committedOffset(RESUME_TOPIC, RESUME_GROUP, 1))
                                .as("group offset p1 越过停机期").isGreaterThan(mdDown1.offset());
                    });
        }
    }

    // ── S9 读侧 ────────────────────────────────────────────

    @Test
    @Order(10)
    @DisplayName("S9：主断言经 IMediator（真实 Mediator bean）")
    void s9_mediatorIsRealMediator() {
        assertThat(mediator).isInstanceOf(Mediator.class);
    }

    // ── helpers ────────────────────────────────────────────

    private long checkpointCount(String projectionName, String shardExactOrPrefix) {
        return tx.execute(status -> {
            List<ProjectionCheckpointEntity> rows = entityManager.createQuery(
                            "SELECT e FROM ProjectionCheckpointEntity e WHERE e.projectionName = :n",
                            ProjectionCheckpointEntity.class)
                    .setParameter("n", projectionName)
                    .getResultList();
            return rows.stream().filter(r -> r.getShard().startsWith(shardExactOrPrefix)
                    || r.getShard().equals(shardExactOrPrefix)).count();
        });
    }

    private String checkpointPosition(String projectionName, String shard) {
        return tx.execute(status -> entityManager.createQuery(
                        "SELECT e.lastProcessedPosition FROM ProjectionCheckpointEntity e "
                                + "WHERE e.projectionName = :n AND e.shard = :s",
                        String.class)
                .setParameter("n", projectionName)
                .setParameter("s", shard)
                .getSingleResult());
    }

    private static long committedOffset(String topic, String group, int partition) throws Exception {
        try (AdminClient admin = AdminClient.create(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            Map<TopicPartition, OffsetAndMetadata> offsets = admin
                    .listConsumerGroupOffsets(group)
                    .partitionsToOffsetAndMetadata().get(15, TimeUnit.SECONDS);
            OffsetAndMetadata meta = offsets.get(new TopicPartition(topic, partition));
            return meta == null ? -1L : meta.offset();
        }
    }

    private static RecordMetadata produce(String topic, String key, IntegrationEvent payload) throws Exception {
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        properties.put(ProducerConfig.ACKS_CONFIG, "all");
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(properties)) {
            String value = CODEC.encode(new GenericIntegrationEnvelope(payload));
            return producer.send(new ProducerRecord<>(topic, key, value)).get(15, TimeUnit.SECONDS);
        }
    }

    private static RecordMetadata produceToPartition(String topic, int partition, IntegrationEvent payload)
            throws Exception {
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        properties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        properties.put(ProducerConfig.ACKS_CONFIG, "all");
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(properties)) {
            String value = CODEC.encode(new GenericIntegrationEnvelope(payload));
            return producer.send(new ProducerRecord<>(topic, partition, payload.getArId(), value))
                    .get(15, TimeUnit.SECONDS);
        }
    }

    private ConfigurableApplicationContext startResumeApp() {
        // 命令行参数优先于 classpath 上 example-bootstrap application.yaml（否则 root 凭据覆盖 TC）
        String[] args = {
                "--spring.datasource.url=" + MYSQL.getJdbcUrl(),
                "--spring.datasource.username=" + MYSQL.getUsername(),
                "--spring.datasource.password=" + MYSQL.getPassword(),
                "--spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
                "--spring.jpa.hibernate.ddl-auto=update",
                "--spring.jpa.show-sql=false",
                "--spring.main.web-application-type=none",
                "--spring.sql.init.mode=never",
                "--orion.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers(),
                "--spring.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers(),
                "--orion.kafka.consumer-group=" + RESUME_GROUP,
                "--orion.event.consumer-id=" + RESUME_GROUP,
                "--orion.kafka.dlt-enabled=false",
                "--orion.kafka.auto-offset-reset=earliest",
                "--orion.outbox.enabled=false",
                "--orion.projection.enabled=true",
                "--orion.jpa.domain-repository=com.orion.it.cqrs.fidelity.__no_domain_resume__",
                // 禁止 AutoConfigurationPackages 扫到主 IT 的 @QueryHandler（需 MongoQueryExecutor）
                "--orion.handler.scan-packages=com.orion.it.cqrs.fidelity.__no_handlers_resume__",
                "--spring.autoconfigure.exclude="
                        + "org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration,"
                        + "org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration,"
                        + "org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration,"
                        + "com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig,"
                        + "com.orion.eventbus.redis.config.OrionEventBusRedisAutoConfig,"
                        + "com.orion.eventbus.redis.config.RedisStreamConsumerAutoConfig,"
                        + "com.orion.outbox.jpa.config.OutboxJpaAutoConfig,"
                        + "org.redisson.spring.starter.RedissonAutoConfigurationV2"
        };
        return new SpringApplicationBuilder(ResumeTestApp.class).run(args);
    }

    private static Set<String> checkpointShards(ConfigurableApplicationContext ctx, String projectionName) {
        TransactionTemplate localTx = ctx.getBean(TransactionTemplate.class);
        return localTx.execute(status -> {
            EntityManager em = ctx.getBean(EntityManager.class);
            List<String> shards = em.createQuery(
                            "SELECT e.shard FROM ProjectionCheckpointEntity e WHERE e.projectionName = :n",
                            String.class)
                    .setParameter("n", projectionName)
                    .getResultList();
            return Set.copyOf(shards);
        });
    }

    private static String checkpointPosition(ConfigurableApplicationContext ctx, String projectionName, String shard) {
        TransactionTemplate localTx = ctx.getBean(TransactionTemplate.class);
        return localTx.execute(status -> {
            EntityManager em = ctx.getBean(EntityManager.class);
            return em.createQuery(
                            "SELECT e.lastProcessedPosition FROM ProjectionCheckpointEntity e "
                                    + "WHERE e.projectionName = :n AND e.shard = :s",
                            String.class)
                    .setParameter("n", projectionName)
                    .setParameter("s", shard)
                    .getSingleResult();
        });
    }

    private static PartitionProbe partitionsOfKey(String topic, String key, int expected) {
        List<TopicPartition> parts = new ArrayList<>();
        for (int p = 0; p < ORDER_PARTITIONS; p++) {
            parts.add(new TopicPartition(topic, p));
        }
        Set<Integer> partitions = new HashSet<>();
        int matched = 0;
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "c6b-probe-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName(),
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName()))) {
            consumer.assign(parts);
            consumer.seekToBeginning(parts);
            long deadline = System.currentTimeMillis() + 12_000L;
            while (System.currentTimeMillis() < deadline && matched < expected) {
                for (var r : consumer.poll(Duration.ofMillis(400))) {
                    if (key.equals(r.key())) {
                        partitions.add(r.partition());
                        matched++;
                    }
                }
            }
        }
        return new PartitionProbe(matched, partitions);
    }

    record PartitionProbe(int matched, Set<Integer> partitions) {
    }

    // ── domain / read models ───────────────────────────────

    record FidelityReadQuery(String eventId) implements Query<Optional<String>> {
    }

    record FidelityMongoQuery(String arId) implements Query<Optional<String>> {
    }

    @QueryHandler
    static class FidelityReadQueryHandler implements RequestHandler<FidelityReadQuery, Optional<String>> {
        private final FidelityReadRepository repo;

        FidelityReadQueryHandler(FidelityReadRepository repo) {
            this.repo = repo;
        }

        @Override
        public Optional<String> exec(FidelityReadQuery request) {
            return repo.findByEventId(request.eventId()).map(FidelityReadEntity::getEventId);
        }
    }

    @QueryHandler
    static class FidelityMongoQueryHandler implements RequestHandler<FidelityMongoQuery, Optional<String>> {
        private final MongoQueryExecutor executor;

        FidelityMongoQueryHandler(MongoQueryExecutor executor) {
            this.executor = executor;
        }

        @Override
        public Optional<String> exec(FidelityMongoQuery request) {
            return executor.single(
                            MONGO_COLL,
                            MongoQueryBuilder.create().eq("_id", request.arId()),
                            MongoDoc.class)
                    .map(MongoDoc::getStatus);
        }
    }

    static class MongoDoc {
        private String status;

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }
    }

    @Entity
    @Table(name = "c6b_fid_write")
    static class FidelityWriteEntity extends AggregateRoot<FidelityId> {
        @Column(name = "label")
        private String label;

        protected FidelityWriteEntity() {
        }

        FidelityWriteEntity(String id, String label) {
            super(new FidelityId(id));
            this.label = label;
            raiseEvent(new FidelityDomainEvent());
        }
    }

    @Embeddable
    static class FidelityId implements EntityId {
        @Column(name = "agg_id")
        private String value;

        protected FidelityId() {
        }

        FidelityId(String value) {
            this.value = value;
        }

        @Override
        public String getValue() {
            return value;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof FidelityId that)) {
                return false;
            }
            return value != null ? value.equals(that.value) : that.value == null;
        }

        @Override
        public int hashCode() {
            return value != null ? value.hashCode() : 0;
        }
    }

    @Published(delivery = Delivery.LOCAL)
    static class FidelityDomainEvent extends DomainEvent {
    }

    @Entity
    @Table(name = "c6b_fid_read")
    static class FidelityReadEntity {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        private String eventId;

        protected FidelityReadEntity() {
        }

        FidelityReadEntity(String eventId) {
            this.eventId = eventId;
        }

        public String getEventId() {
            return eventId;
        }
    }

    interface FidelityWriteRepository extends JpaRepository<FidelityWriteEntity, FidelityId> {
    }

    interface FidelityReadRepository extends JpaRepository<FidelityReadEntity, Long> {
        Optional<FidelityReadEntity> findByEventId(String eventId);
    }

    static class CommandService {
        private final DomainEventCollector collector;
        private final FidelityWriteRepository repo;

        CommandService(DomainEventCollector collector, FidelityWriteRepository repo) {
            this.collector = collector;
            this.repo = repo;
        }

        @Transactional
        public String doWork(String id) {
            FidelityWriteEntity agg = new FidelityWriteEntity(id, "fidelity");
            String eventId = agg.getEvents().get(0).getId();
            repo.save(agg);
            collector.collectFrom(agg);
            return eventId;
        }
    }

    static class FidelityCounters {
        final AtomicReferencePhase phase = new AtomicReferencePhase();
        final AtomicBoolean boom = new AtomicBoolean();
        final AtomicInteger inTxEntered = new AtomicInteger();
        final AtomicInteger afterCommitEntered = new AtomicInteger();
        final AtomicInteger boomThrowEntered = new AtomicInteger();
        final AtomicInteger asyncJpaOnCount = new AtomicInteger();
        final AtomicInteger mongoOnCount = new AtomicInteger();
        final AtomicInteger checkpointBoomEntered = new AtomicInteger();
        /** S5：首次 checkpoint 失败后 countDown，测试断言 JPA 回滚 */
        volatile CountDownLatch firstCheckpointBoomLatch = new CountDownLatch(0);
        /** S5：放行第二次 checkpoint 成功 */
        volatile CountDownLatch allowSecondCheckpointLatch = new CountDownLatch(0);
        final List<String> orderIds = new CopyOnWriteArrayList<>();

        void reset() {
            boom.set(false);
            inTxEntered.set(0);
            afterCommitEntered.set(0);
            boomThrowEntered.set(0);
            asyncJpaOnCount.set(0);
            mongoOnCount.set(0);
            checkpointBoomEntered.set(0);
            firstCheckpointBoomLatch = new CountDownLatch(0);
            allowSecondCheckpointLatch = new CountDownLatch(0);
            orderIds.clear();
            phase.set(ProjectionDispatchPhase.IN_TRANSACTION);
        }

        /** S5 状态机：首次 store#checkpoint 必失败，第二次放行。 */
        void armMongoCheckpointBoom() {
            checkpointBoomEntered.set(0);
            firstCheckpointBoomLatch = new CountDownLatch(1);
            allowSecondCheckpointLatch = new CountDownLatch(1);
        }
    }

    /**
     * 包装生产 {@link JpaProjectionCheckpointStore}：仅当 S5 arm 后首次 {@code checkpoint}
     * 抛错（design §4.3 步 2），委托仍为生产 store（非 mock 主证据）。
     */
    static final class CheckpointBoomStore implements ProjectionCheckpointStore {
        private final ProjectionCheckpointStore delegate;
        private final FidelityCounters counters;

        CheckpointBoomStore(ProjectionCheckpointStore delegate, FidelityCounters counters) {
            this.delegate = delegate;
            this.counters = counters;
        }

        ProjectionCheckpointStore delegate() {
            return delegate;
        }

        @Override
        public void checkpoint(ProjectionCheckpoint checkpoint) {
            if ("FidelityMongo".equals(checkpoint.getProjectionName())
                    && counters.allowSecondCheckpointLatch.getCount() > 0
                    && counters.checkpointBoomEntered.get() == 0) {
                counters.checkpointBoomEntered.incrementAndGet();
                counters.firstCheckpointBoomLatch.countDown();
                throw new RuntimeException("fidelity mongo checkpoint boom (S5 step2)");
            }
            if ("FidelityMongo".equals(checkpoint.getProjectionName())
                    && counters.allowSecondCheckpointLatch.getCount() > 0) {
                try {
                    if (!counters.allowSecondCheckpointLatch.await(30, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("S5: timed out waiting to allow second checkpoint");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }
            delegate.checkpoint(checkpoint);
        }
    }

    /** tiny holder to avoid raw AtomicReference import clash noise */
    static class AtomicReferencePhase {
        private volatile ProjectionDispatchPhase v = ProjectionDispatchPhase.IN_TRANSACTION;

        void set(ProjectionDispatchPhase p) {
            v = p;
        }

        ProjectionDispatchPhase get() {
            return v;
        }
    }

    // integration events
    @Subscribe(ASYNC_TOPIC)
    @Published(delivery = Delivery.DISTRIBUTED, topic = ASYNC_TOPIC)
    @RegisteredEvent(type = ASYNC_TOPIC, version = 1)
    static class FidelityAsyncEvent extends IntegrationEvent {
        private final String arId;
        private final String status;

        FidelityAsyncEvent(String arId, String status) {
            super();
            this.arId = arId;
            this.status = status;
        }

        @Override
        public String getArId() {
            return arId;
        }

        public String getStatus() {
            return status;
        }
    }

    @Subscribe(MONGO_TOPIC)
    @Published(delivery = Delivery.DISTRIBUTED, topic = MONGO_TOPIC)
    @RegisteredEvent(type = MONGO_TOPIC, version = 1)
    static class FidelityMongoEvent extends IntegrationEvent {
        private final String arId;
        private final String status;

        FidelityMongoEvent(String arId, String status) {
            super();
            this.arId = arId;
            this.status = status;
        }

        @Override
        public String getArId() {
            return arId;
        }

        public String getStatus() {
            return status;
        }
    }

    @Subscribe(ORDER_TOPIC)
    @Published(delivery = Delivery.DISTRIBUTED, topic = ORDER_TOPIC)
    @RegisteredEvent(type = ORDER_TOPIC, version = 1)
    static class FidelityOrderEvent extends IntegrationEvent {
        private final String arId;
        private final int seq;

        FidelityOrderEvent(String arId, int seq) {
            super();
            this.arId = arId;
            this.seq = seq;
        }

        @Override
        public String getArId() {
            return arId;
        }
    }

    static class GenericIntegrationEnvelope implements IntegrationEventData<IntegrationEvent> {
        private final IntegrationEvent payload;
        private final String eventId;
        private final Instant timestamp;
        private final String topic;

        GenericIntegrationEnvelope(IntegrationEvent payload) {
            this.payload = payload;
            this.eventId = payload.getId();
            this.timestamp = Instant.now();
            this.topic = topicFor(payload);
        }

        @Override
        public String getEventId() {
            return eventId;
        }

        @Override
        public Instant getTimestamp() {
            return timestamp;
        }

        @Override
        public String getTopic() {
            return topic;
        }

        private static String topicFor(IntegrationEvent payload) {
            if (payload instanceof FidelityAsyncEvent) {
                return ASYNC_TOPIC;
            }
            if (payload instanceof FidelityMongoEvent) {
                return MONGO_TOPIC;
            }
            if (payload instanceof ResumeEvent) {
                return RESUME_TOPIC;
            }
            return ORDER_TOPIC;
        }

        @Override
        public IntegrationEvent getPayload() {
            return payload;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Class<IntegrationEvent> getType() {
            return (Class<IntegrationEvent>) payload.getClass();
        }
    }

    // ── TestApp ────────────────────────────────────────────

    @SpringBootConfiguration
    @EnableConfigurationProperties(KafkaEventBusProperties.class)
    @EnableAutoConfiguration(exclude = {
            WebMvcAutoConfiguration.class,
            OrionEventBusKafkaAutoConfig.class,
            OrionEventBusRedisAutoConfig.class,
            RedisStreamConsumerAutoConfig.class,
            OutboxJpaAutoConfig.class,
            RedissonAutoConfigurationV2.class
    })
    // 仅扫本 IT 实体/仓储；生产 com.orion.jpa.* / projection.jpa 由 AutoConfig 负责，避免双注册
    // considerNestedRepositories：S* 实体/仓储为唯一测试类内嵌套类型（D1 冻结单类）
    @EntityScan(basePackages = "com.orion.it.cqrs.fidelity")
    @EnableJpaRepositories(basePackages = "com.orion.it.cqrs.fidelity", considerNestedRepositories = true)
    @ImportAutoConfiguration({
            MongoAutoConfiguration.class,
            MongoDataAutoConfiguration.class,
            KafkaConsumerAutoConfig.class,
            KafkaTopicAdminAutoConfig.class
    })
    static class TestApp {

        @Bean
        FidelityCounters fidelityCounters() {
            return new FidelityCounters();
        }

        /**
         * 包装生产 JpaProjectionCheckpointStore（AutoConfig 创建后）：S5 注入首次 checkpoint 失败。
         * 不替换为 mock；delegate 仍是生产 store。
         */
        @Bean
        static BeanPostProcessor checkpointBoomStorePostProcessor(FidelityCounters counters) {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                    if (bean instanceof JpaProjectionCheckpointStore jpaStore
                            && !(bean instanceof CheckpointBoomStore)) {
                        return new CheckpointBoomStore(jpaStore, counters);
                    }
                    return bean;
                }
            };
        }

        @Bean
        EventJsonCodec eventJsonCodec() {
            return CODEC;
        }

        /**
         * 生产 TopicRegistry 也实现同接口；@Primary 消 NoUnique（KafkaConsumerAutoConfig
         * ObjectProvider.getIfAvailable 多候选会炸）。Fidelity 专用 topic 映射。
         */
        @Bean
        @Primary
        EventTopicProvider topicProvider() {
            return () -> Set.of(ASYNC_TOPIC, MONGO_TOPIC, ORDER_TOPIC);
        }

        @Bean
        @Primary
        IntegrationEventTypeResolver typeResolver() {
            return topic -> switch (topic) {
                case ASYNC_TOPIC -> FidelityAsyncEvent.class;
                case MONGO_TOPIC -> FidelityMongoEvent.class;
                case ORDER_TOPIC -> FidelityOrderEvent.class;
                default -> null;
            };
        }

        /**
         * Outbox 旁路：enabled=false 时 OutboxJpaAutoConfig 不装；starter-jpa 仍求值
         * DomainEventBatchProcessor / EventPublisherListener 参数。
         * <p>真实 {@link JpaOutboxEventFactory} + claim 成功，保留生产 AFTER_COMMIT 链
         * （DomainEventBatchProcessor → TransactionCommittedEvent → EventPublisherListener →
         * 生产 InMemoryEventBus → EventHandlerInvoker）。禁止 mock EventBus。</p>
         */
        @Bean
        OutboxEventRepository outboxEventRepository() {
            return mock(OutboxEventRepository.class);
        }

        @Bean
        OutboxEventFactory outboxEventFactory() {
            return new JpaOutboxEventFactory();
        }

        @Bean
        OutboxEventService outboxEventService() {
            OutboxEventService svc = mock(OutboxEventService.class);
            when(svc.claim(any(OutboxDeliveryKey.class), anyString())).thenReturn(true);
            when(svc.markSucceed(any(OutboxDeliveryKey.class), anyString())).thenReturn(true);
            when(svc.markFailed(any(OutboxDeliveryKey.class), anyString(), any())).thenReturn(true);
            return svc;
        }

        @Bean
        InMemoryOutboxSnapshots outboxDeliverySnapshots() {
            return new InMemoryOutboxSnapshots();
        }

        /**
         * 保持 S1–S3 的生产 AFTER_COMMIT 快照回放：LOCAL 走真实 in-memory domain bus；
         * 本 IT 的 DISTRIBUTED fixture 只验证消费链，不允许向 Kafka 发送测试数据。
         */
        @Bean
        OutboxChannelPublisher outboxChannelPublisher(
                DomainEventBus domainEventBus, EventBusImplementation brokerCapability) {
            return new DefaultOutboxChannelPublisher(domainEventBus, brokerCapability);
        }

        @Bean
        EventBusImplementation brokerCapability() {
            return new FailLoudBroker("fidelity-test-broker");
        }

        @Bean
        WorkerIdGenerator workerIdGenerator() {
            WorkerIdGenerator gen = mock(WorkerIdGenerator.class);
            when(gen.currentWorkerId()).thenReturn("c6b-fidelity-worker");
            return gen;
        }

        @Bean
        CommandService commandService(DomainEventCollector collector, FidelityWriteRepository repo) {
            return new CommandService(collector, repo);
        }

        @Bean
        FidelityReadQueryHandler fidelityReadQueryHandler(FidelityReadRepository repo) {
            return new FidelityReadQueryHandler(repo);
        }

        @Bean
        FidelityMongoQueryHandler fidelityMongoQueryHandler(MongoQueryExecutor executor) {
            return new FidelityMongoQueryHandler(executor);
        }

        @Bean
        MongoQueryExecutor mongoQueryExecutor(MongoTemplate mongoTemplate) {
            return new MongoQueryExecutor(mongoTemplate);
        }

        /** 同步投影：按 phase 写入读模型 / boom（经生产 LocalProjectionRegistrar） */
        @Bean
        SmartInitializingSingleton syncProjectionBinder(LocalProjectionRegistrar registrar,
                                                        EntityManager em,
                                                        FidelityCounters c) {
            return () -> {
                registrar.register(FidelityDomainEvent.class, new Projection<FidelityDomainEvent>() {
                    @Override
                    public void on(FidelityDomainEvent event) {
                        if (c.phase.get() != ProjectionDispatchPhase.IN_TRANSACTION) {
                            return;
                        }
                        c.inTxEntered.incrementAndGet();
                        em.persist(new FidelityReadEntity(event.getId()));
                        if (c.boom.get()) {
                            throw new RuntimeException("fidelity boom");
                        }
                    }

                    @Override
                    public String projectionName() {
                        return "FidelityInTx";
                    }
                }, ProjectionDispatchPhase.IN_TRANSACTION);

                registrar.register(FidelityDomainEvent.class, new Projection<FidelityDomainEvent>() {
                    @Override
                    public void on(FidelityDomainEvent event) {
                        if (c.phase.get() != ProjectionDispatchPhase.AFTER_COMMIT) {
                            return;
                        }
                        c.afterCommitEntered.incrementAndGet();
                        if (c.boom.get()) {
                            c.boomThrowEntered.incrementAndGet();
                            throw new RuntimeException("fidelity boom");
                        }
                        em.persist(new FidelityReadEntity(event.getId()));
                    }

                    @Override
                    public String projectionName() {
                        return "FidelityAfterCommit";
                    }
                }, ProjectionDispatchPhase.AFTER_COMMIT);
            };
        }

        @Bean
        Projection<FidelityAsyncEvent> fidelityAsyncJpaProjection(EntityManager em, FidelityCounters c) {
            return new Projection<>() {
                @Override
                public void on(FidelityAsyncEvent event) {
                    c.asyncJpaOnCount.incrementAndGet();
                    em.persist(new FidelityReadEntity(event.getId()));
                }

                @Override
                public String projectionName() {
                    return "FidelityAsyncJpa";
                }
            };
        }

        @Bean
        Projection<FidelityMongoEvent> fidelityMongoProjection(MongoTemplate mongo, FidelityCounters c) {
            // S5：仅 Mongo upsert；checkpoint 失败由 CheckpointBoomStore 在 store 边界抛（design §4.3）
            return new Projection<>() {
                @Override
                public void on(FidelityMongoEvent event) {
                    c.mongoOnCount.incrementAndGet();
                    org.springframework.data.mongodb.core.query.Query q =
                            org.springframework.data.mongodb.core.query.Query.query(
                                    Criteria.where("_id").is(event.getArId()));
                    Update u = new Update()
                            .set("status", event.getStatus())
                            .setOnInsert("_id", event.getArId());
                    mongo.upsert(q, u, MONGO_COLL);
                }

                @Override
                public String projectionName() {
                    return "FidelityMongo";
                }
            };
        }

        @Bean
        Projection<FidelityOrderEvent> fidelityOrderProjection(FidelityCounters c) {
            return new Projection<>() {
                @Override
                public void on(FidelityOrderEvent event) {
                    c.orderIds.add(event.getId());
                }

                @Override
                public String projectionName() {
                    return "FidelityOrder";
                }
            };
        }
    }

    /**
     * Outbox JPA 被本 IT 有意旁路时，仍保留 durable publish 的 append/reload 语义，
     * 使 S1–S3 走与生产一致的 committed snapshot 链。
     */
    private static final class InMemoryOutboxSnapshots
            implements OutboxDeliveryWriter, OutboxDeliveryReader {
        private final Map<OutboxDeliveryKey, OutboxDelivery> deliveries = new ConcurrentHashMap<>();

        @Override
        public void appendAll(List<OutboxDelivery> snapshots) {
            for (OutboxDelivery delivery : snapshots) {
                OutboxDeliveryKey key = OutboxDeliveryKey.from(delivery);
                if (deliveries.putIfAbsent(key, delivery) != null) {
                    throw new IllegalStateException("duplicate in-memory outbox delivery: " + key);
                }
            }
        }

        @Override
        public OutboxDelivery require(OutboxDeliveryKey key) {
            OutboxDelivery delivery = deliveries.get(key);
            if (delivery == null) {
                throw new IllegalStateException("missing in-memory outbox delivery: " + key);
            }
            return delivery;
        }
    }

    private record FailLoudBroker(String type) implements EventBusImplementation {
        @Override
        public void publish(OutboxDelivery delivery) {
            throw new AssertionError("ProjectionFidelityIT must not publish fixture records to a broker");
        }
    }

    // ── S7 Resume 双 ctx App（同文件 private 辅助，不拆测试类） ──

    @Subscribe(RESUME_TOPIC)
    @Published(delivery = Delivery.DISTRIBUTED, topic = RESUME_TOPIC)
    @RegisteredEvent(type = RESUME_TOPIC, version = 1)
    static class ResumeEvent extends IntegrationEvent {
        private final String arId;

        ResumeEvent(String arId) {
            super();
            this.arId = arId;
        }

        @Override
        public String getArId() {
            return arId;
        }
    }

    static class ResumeProjection implements Projection<ResumeEvent> {
        private final ConcurrentHashMap<String, AtomicInteger> counts = new ConcurrentHashMap<>();

        @Override
        public void on(ResumeEvent event) {
            counts.computeIfAbsent(event.getId(), k -> new AtomicInteger()).incrementAndGet();
        }

        @Override
        public String projectionName() {
            return "FidelityResume";
        }

        int count(String eventId) {
            AtomicInteger n = counts.get(eventId);
            return n == null ? 0 : n.get();
        }
    }

    /**
     * S7 独立 Spring 上下文：生产 C5 AutoConfig + KafkaConsumer 翼；与主 TestApp 同 group 隔离。
     */
    @SpringBootConfiguration
    @EnableConfigurationProperties(KafkaEventBusProperties.class)
    @EnableAutoConfiguration(exclude = {
            WebMvcAutoConfiguration.class,
            MongoAutoConfiguration.class,
            MongoDataAutoConfiguration.class,
            OrionEventBusKafkaAutoConfig.class,
            OrionEventBusRedisAutoConfig.class,
            RedisStreamConsumerAutoConfig.class,
            OutboxJpaAutoConfig.class,
            RedissonAutoConfigurationV2.class
    })
    @ImportAutoConfiguration({
            KafkaConsumerAutoConfig.class,
            KafkaTopicAdminAutoConfig.class
    })
    static class ResumeTestApp {

        @Bean
        EventJsonCodec eventJsonCodec() {
            return CODEC;
        }

        @Bean
        @Primary
        EventTopicProvider topicProvider() {
            return () -> Set.of(RESUME_TOPIC);
        }

        @Bean
        @Primary
        IntegrationEventTypeResolver typeResolver() {
            return topic -> RESUME_TOPIC.equals(topic) ? ResumeEvent.class : null;
        }

        @Bean
        ResumeProjection resumeProjection() {
            return new ResumeProjection();
        }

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
        com.orion.event.bus.EventBus eventBus() {
            return mock(com.orion.event.bus.EventBus.class);
        }

        @Bean
        EventBusImplementation brokerCapability() {
            return new FailLoudBroker("fidelity-resume-test-broker");
        }
    }
}
