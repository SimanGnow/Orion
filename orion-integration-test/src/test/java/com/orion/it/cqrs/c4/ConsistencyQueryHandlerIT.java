package com.orion.it.cqrs.c4;

import com.orion.api.annotation.QueryHandler;
import com.orion.api.command.Query;
import com.orion.core.application.RequestHandler;
import com.orion.core.application.mediator.IMediator;
import com.orion.core.application.mediator.impl.HandlerRegistry;
import com.orion.core.application.mediator.impl.Mediator;
import com.orion.core.application.mediator.impl.PipelineBehaviorRegistry;
import com.orion.core.event.DomainEventCollector;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.it.projection.ReadModelEntity;
import com.orion.it.projection.ReadModelRepository;
import com.orion.it.projection.RollbackAggregate;
import com.orion.it.projection.RollbackAggregateRepository;
import com.orion.it.projection.RollbackTestEvent;
import com.orion.it.projection.TestAggregateId;
import com.orion.core.event.data.GenericDomainEventData;
import com.orion.core.event.domain.DomainEventBatchPublisher;
import com.orion.core.event.domain.DomainEventEnvelope;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.projection.LocalProjectionRegistrar;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionDispatchPhase;
import com.orion.spring.event.DefaultDomainEventCollector;
import com.orion.spring.event.domain.DomainEventTransactionCommittedEvent;
import com.orion.spring.event.domain.DomainProjectionRegistrar;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import jakarta.persistence.EntityManager;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C4 验收 ①②④：命令 → 投影 → {@link IMediator}+{@link QueryHandler} 读回。
 *
 * <p>同事务强一致 vs AFTER_COMMIT 最终一致行为差（ADR-0006 §2.6）。
 * AFTER_COMMIT 路径：事务内发布 {@link DomainEventTransactionCommittedEvent}，
 * {@code @TransactionalEventListener}+{@code REQUIRES_NEW} 再调 {@link EventHandlerInvoker}
 * （镜像生产 AFTER_COMMIT 时机；Outbox claim 状态机归 P0 IT）。</p>
 *
 * <p>C5 followup #1：本类位于 {@code com.orion.it.cqrs.c4}，与 projection 包 IT 扫描隔离。</p>
 */
@SpringBootTest(classes = ConsistencyQueryHandlerIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
@DisplayName("C4：一致性两路径 + QueryHandler 读回")
class ConsistencyQueryHandlerIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Autowired
    CommandService commandService;

    @Autowired
    IMediator mediator;

    @Autowired
    RollbackAggregateRepository aggregateRepo;

    @Autowired
    ReadModelRepository readModelRepo;

    @Autowired
    AtomicReference<ProjectionDispatchPhase> activePhase;

    @Autowired
    AtomicBoolean boomOnProjection;

    /** AFTER_COMMIT 投影进入 body（phase 匹配后）次数 — 证明桥/handler 实际跑过。 */
    @Autowired
    AtomicInteger afterCommitEnteredCount;

    /** 进入 boom throw 分支次数 — 证明「投影实际失败」而非桥未跑的假绿。 */
    @Autowired
    AtomicInteger boomThrowEnteredCount;

    @Autowired
    AtomicInteger inTransactionEnteredCount;

    @BeforeEach
    void clean() {
        readModelRepo.deleteAll();
        aggregateRepo.deleteAll();
        boomOnProjection.set(false);
        afterCommitEnteredCount.set(0);
        boomThrowEnteredCount.set(0);
        inTransactionEnteredCount.set(0);
    }

    @Test
    @DisplayName("① IN_TRANSACTION 成功：命令返回后 QueryHandler 立即读到读模型（无滞后）")
    void inTransaction_success_queryHandlerSeesReadModelImmediately() {
        activePhase.set(ProjectionDispatchPhase.IN_TRANSACTION);

        String eventId = commandService.doWork("c4-it-1");

        assertThat(aggregateRepo.count()).as("写模型已提交").isEqualTo(1);
        assertThat(inTransactionEnteredCount.get()).as("IN_TRANSACTION 投影须实际进入").isEqualTo(1);
        // 同事务投影：命令返回时读模型已可见，无 Awaitility
        @SuppressWarnings("unchecked")
        Optional<String> seen = (Optional<String>) mediator.send(new FindReadModelQuery(eventId));
        assertThat(seen).as("IN_TRANSACTION：QueryHandler 立即命中").contains(eventId);
        assertThat(readModelRepo.count()).isEqualTo(1);
        assertThat(boomThrowEnteredCount.get()).isZero();
    }

    @Test
    @DisplayName("② AFTER_COMMIT 成功：提交后投影再写；QueryHandler 经短暂等待读回")
    void afterCommit_success_queryHandlerSeesReadModel() {
        activePhase.set(ProjectionDispatchPhase.AFTER_COMMIT);

        String eventId = commandService.doWork("c4-ac-1");

        assertThat(aggregateRepo.count()).as("写模型先提交").isEqualTo(1);

        Awaitility.await().atMost(Duration.ofSeconds(5)).pollInterval(Duration.ofMillis(50))
                .untilAsserted(() -> {
                    assertThat(afterCommitEnteredCount.get())
                            .as("AFTER_COMMIT 投影须实际进入（非仅写模型提交）")
                            .isEqualTo(1);
                    @SuppressWarnings("unchecked")
                    Optional<String> seen = (Optional<String>) mediator.send(new FindReadModelQuery(eventId));
                    assertThat(seen)
                            .as("AFTER_COMMIT：投影完成后 QueryHandler 读回")
                            .contains(eventId);
                });
        assertThat(readModelRepo.count()).isEqualTo(1);
        assertThat(boomThrowEnteredCount.get()).isZero();
    }

    @Test
    @DisplayName("② AFTER_COMMIT 投影失败：投影实际进入 throw；写模型仍在；读模型无")
    void afterCommit_projectionFails_writeModelSurvives() {
        activePhase.set(ProjectionDispatchPhase.AFTER_COMMIT);
        boomOnProjection.set(true);

        String eventId = commandService.doWork("c4-ac-fail");

        assertThat(aggregateRepo.count()).as("写模型已提交且不被投影失败回滚").isEqualTo(1);

        // 须证明进入 throw 分支恰好一次（输入 flag 本身不能作观测）
        Awaitility.await().atMost(Duration.ofSeconds(5)).pollInterval(Duration.ofMillis(50))
                .untilAsserted(() -> {
                    assertThat(afterCommitEnteredCount.get())
                            .as("AFTER_COMMIT 投影 body 须进入")
                            .isEqualTo(1);
                    assertThat(boomThrowEnteredCount.get())
                            .as("须进入 boom throw 分支恰好一次")
                            .isEqualTo(1);
                });

        assertThat(readModelRepo.count()).as("投影 boom：读模型不应落库").isZero();
        @SuppressWarnings("unchecked")
        Optional<String> seen = (Optional<String>) mediator.send(new FindReadModelQuery(eventId));
        assertThat(seen).isEmpty();
        assertThat(aggregateRepo.count()).as("写模型仍存活").isEqualTo(1);
    }

    // ── Query ──────────────────────────────────────────────

    /**
     * 读侧经真实 {@link IMediator} + {@link QueryHandler}（C4 验收④）。
     * <p>包隔离：本 IT 在 {@code com.orion.it.cqrs.c4}，不在 {@code com.orion.it.projection}
     * 的 AutoConfigurationPackages 扫描下，避免污染 AsyncProjectionAutoConfigIT。</p>
     */
    record FindReadModelQuery(String eventId) implements Query<Optional<String>> {
    }

    @QueryHandler
    static class FindReadModelQueryHandler implements RequestHandler<FindReadModelQuery, Optional<String>> {
        private final ReadModelRepository repo;

        FindReadModelQueryHandler(ReadModelRepository repo) {
            this.repo = repo;
        }

        @Override
        public Optional<String> exec(FindReadModelQuery request) {
            return repo.findByEventId(request.eventId()).map(ReadModelEntity::getEventId);
        }
    }

    // ── App ────────────────────────────────────────────────

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackages = {"com.orion.it.projection", "com.orion.jpa.entity", "com.orion.projection.jpa"})
    @EnableJpaRepositories(basePackages = {"com.orion.it.projection", "com.orion.jpa.repository"})
    static class TestApp {

        @Bean
        AtomicReference<ProjectionDispatchPhase> activePhase() {
            return new AtomicReference<>(ProjectionDispatchPhase.IN_TRANSACTION);
        }

        @Bean
        AtomicBoolean boomOnProjection() {
            return new AtomicBoolean(false);
        }

        @Bean
        AtomicInteger afterCommitEnteredCount() {
            return new AtomicInteger();
        }

        @Bean
        AtomicInteger boomThrowEnteredCount() {
            return new AtomicInteger();
        }

        @Bean
        AtomicInteger inTransactionEnteredCount() {
            return new AtomicInteger();
        }

        @Bean
        EventHandlerInvoker eventHandlerInvoker() {
            return new EventHandlerInvoker();
        }

        @Bean
        InTransactionProjectionDispatcher inTransactionProjectionDispatcher() {
            return new InTransactionProjectionDispatcher();
        }

        @Bean
        DomainProjectionRegistrar domainProjectionRegistrar(EventHandlerInvoker invoker,
                                                            InTransactionProjectionDispatcher dispatcher,
                                                            ApplicationContext ctx) {
            DomainProjectionRegistrar registrar = new DomainProjectionRegistrar(invoker, dispatcher);
            registrar.setApplicationContext(ctx);
            return registrar;
        }

        /**
         * 事务内发布 DomainEventTransactionCommittedEvent（跳过 Outbox claim；时机与生产一致）。
         */
        @Bean
        DomainEventBatchPublisher domainEventBatchPublisher(ApplicationEventPublisher publisher) {
            return (List<DomainEventEnvelope> envelopes) -> {
                List<GenericDomainEventData<?>> domainEvents = new ArrayList<>();
                for (DomainEventEnvelope envelope : envelopes) {
                    for (com.orion.core.event.DomainEvent event : envelope.events()) {
                        domainEvents.add(GenericDomainEventData.fromEvent(event));
                    }
                }
                if (!domainEvents.isEmpty()) {
                    publisher.publishEvent(new DomainEventTransactionCommittedEvent(this, domainEvents));
                }
            };
        }

        /**
         * 镜像 EventPublisherListener 的 AFTER_COMMIT + REQUIRES_NEW：提交后再跑 EventHandlerInvoker。
         */
        @Bean
        AfterCommitProjectionBridge afterCommitProjectionBridge(EventHandlerInvoker invoker) {
            return new AfterCommitProjectionBridge(invoker);
        }

        @Bean
        DefaultDomainEventCollector domainEventCollector(DomainEventBatchPublisher batchPublisher,
                                                         InTransactionProjectionDispatcher dispatcher) {
            return new DefaultDomainEventCollector(batchPublisher, dispatcher);
        }

        @Bean
        CommandService commandService(DomainEventCollector collector, RollbackAggregateRepository repo) {
            return new CommandService(collector, repo);
        }

        @Bean
        FindReadModelQueryHandler findReadModelQueryHandler(ReadModelRepository repo) {
            return new FindReadModelQueryHandler(repo);
        }

        @Bean
        HandlerRegistry handlerRegistry(ApplicationContext ctx) {
            return new HandlerRegistry(ctx);
        }

        @Bean
        PipelineBehaviorRegistry pipelineBehaviorRegistry() {
            return new PipelineBehaviorRegistry();
        }

        /** 真实 Mediator + HandlerRegistry 发现 @QueryHandler（C4 冻结读侧路径）。 */
        @Bean
        IMediator mediator(HandlerRegistry handlers, PipelineBehaviorRegistry filters) {
            return new Mediator(handlers, filters);
        }

        /**
         * 两 phase 各一 projectionName（gate 1）。进入 body / throw 前递增计数，防假绿。
         */
        @Bean
        SmartInitializingSingleton c4ProjectionRegistrar(LocalProjectionRegistrar registrar,
                                                         EntityManager em,
                                                         AtomicReference<ProjectionDispatchPhase> phase,
                                                         AtomicBoolean boom,
                                                         @Qualifier("afterCommitEnteredCount") AtomicInteger afterCommitEntered,
                                                         @Qualifier("boomThrowEnteredCount") AtomicInteger boomThrowEntered,
                                                         @Qualifier("inTransactionEnteredCount") AtomicInteger inTxEntered) {
            return () -> {
                registrar.register(RollbackTestEvent.class, new Projection<RollbackTestEvent>() {
                    @Override
                    public void on(RollbackTestEvent event) {
                        if (phase.get() != ProjectionDispatchPhase.IN_TRANSACTION) {
                            return;
                        }
                        inTxEntered.incrementAndGet();
                        em.persist(new ReadModelEntity(event.getId()));
                    }

                    @Override
                    public String projectionName() {
                        return "C4InTxSuccess";
                    }
                }, ProjectionDispatchPhase.IN_TRANSACTION);

                registrar.register(RollbackTestEvent.class, new Projection<RollbackTestEvent>() {
                    @Override
                    public void on(RollbackTestEvent event) {
                        if (phase.get() != ProjectionDispatchPhase.AFTER_COMMIT) {
                            return;
                        }
                        afterCommitEntered.incrementAndGet();
                        if (boom.get()) {
                            // 进入 throw 前计数 — 失败用例断言恰好 1，排除桥/handler 未跑
                            boomThrowEntered.incrementAndGet();
                            throw new RuntimeException("c4 after-commit projection boom");
                        }
                        em.persist(new ReadModelEntity(event.getId()));
                    }

                    @Override
                    public String projectionName() {
                        return "C4AfterCommitSuccess";
                    }
                }, ProjectionDispatchPhase.AFTER_COMMIT);
            };
        }
    }

    /**
     * AFTER_COMMIT 桥：@TransactionalEventListener 默认 phase=AFTER_COMMIT。
     */
    static class AfterCommitProjectionBridge {
        private final EventHandlerInvoker invoker;

        AfterCommitProjectionBridge(EventHandlerInvoker invoker) {
            this.invoker = invoker;
        }

        @TransactionalEventListener
        @Transactional(propagation = Propagation.REQUIRES_NEW)
        public void onCommitted(DomainEventTransactionCommittedEvent event) {
            for (GenericDomainEventData<?> data : event.getEvents()) {
                invoker.handle(data);
            }
        }
    }

    static class CommandService {
        private final DomainEventCollector collector;
        private final RollbackAggregateRepository repo;

        CommandService(DomainEventCollector collector, RollbackAggregateRepository repo) {
            this.collector = collector;
            this.repo = repo;
        }

        @Transactional
        public String doWork(String aggId) {
            RollbackAggregate agg = new RollbackAggregate(new TestAggregateId(aggId), "c4-test");
            repo.save(agg);
            // 捕获 raise 的 event id（clear 前）
            String eventId = agg.getEvents().get(0).getId();
            collector.collectFrom(agg);
            return eventId;
        }
    }
}
