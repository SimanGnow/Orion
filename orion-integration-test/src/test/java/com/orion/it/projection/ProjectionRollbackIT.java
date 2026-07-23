package com.orion.it.projection;

import com.orion.core.event.DomainEventCollector;
import com.orion.core.event.domain.DomainEventBatchPublisher;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.projection.LocalProjectionRegistrar;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionDispatchPhase;
import com.orion.spring.event.DefaultDomainEventCollector;
import com.orion.spring.event.domain.DomainProjectionRegistrar;
import com.orion.spring.event.projection.InTransactionProjectionDispatcher;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * C2 同事务强一致回滚 IT（ADR-0006 §2.6，验收 ④）。
 *
 * <p>真容器 MySQL 验证事务边界：命令事务内，IN_TRANSACTION 投影写读模型后抛异常 -&gt; 命令事务回滚
 * -&gt; 写模型（聚合）+ 读模型均不持久化（无脏写）。</p>
 *
 * <p>路径：RollbackService.doWork（@Transactional）-&gt; 持久化 RollbackAggregate（写模型）+ collectFrom
 * -&gt; 提交前 beforeCommit -&gt; persistAndPublish + InTransactionProjectionDispatcher.dispatch -&gt;
 * IN_TRANSACTION 投影写 ReadModelEntity 后抛 RuntimeException -&gt; 命令事务回滚 -&gt;
 * RollbackAggregate + ReadModelEntity 均未落库。</p>
 *
 * <p>装配：C2 生产 bean 手工装配（EventHandlerInvoker + InTransactionProjectionDispatcher +
 * DomainProjectionRegistrar + DefaultDomainEventCollector），与 CoreEventConfig/OrionJpaStarterAutoConfig
 * 同构；DomainEventBatchPublisher（Outbox 持久化）mock（本 IT 聚焦投影同事务回滚边界，Outbox 真实流程
 * 由 P0-* Outbox IT 覆盖）。真 MySQL 事务（Testcontainers）承载写模型/读模型同事务回滚验证。</p>
 */
@SpringBootTest(classes = ProjectionRollbackIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class ProjectionRollbackIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Autowired
    RollbackService rollbackService;

    @Autowired
    RollbackAggregateRepository aggregateRepo;

    @Autowired
    ReadModelRepository readModelRepo;

    @Autowired
    AtomicBoolean projectionInvoked;

    @Test
    @DisplayName("同事务投影失败 -> 命令事务回滚：写模型（聚合）+ 读模型均不持久化（无脏写）")
    void inTransactionProjectionFailure_rollsBackWriteAndReadModel() {
        // 命令事务内：写模型持久化 + 事件触发 IN_TRANSACTION 投影（写读模型 + 抛异常）-> 事务回滚
        assertThatThrownBy(() -> rollbackService.doWork("agg-1"))
                .as("投影异常经 beforeCommit 传播 -> 命令事务回滚（异常链含 projection boom）")
                .satisfies(ex -> {
                    // 异常链（直接或经 Spring 包装）应含 projection boom--排除「异常非投影抛出」的假绿
                    boolean found = false;
                    for (Throwable t = ex; t != null; t = t.getCause()) {
                        if (t.getMessage() != null && t.getMessage().contains("projection boom")) {
                            found = true;
                            break;
                        }
                    }
                    assertThat(found).as("异常链应含 projection boom（投影抛出的根因）").isTrue();
                });

        // 投影确实执行（调用标记）--排除「异常非投影抛出」的假绿
        assertThat(projectionInvoked)
                .as("IN_TRANSACTION 投影应执行（调用标记为 true）")
                .isTrue();
        // 写模型（聚合）回滚 -- 未持久化
        assertThat(aggregateRepo.count())
                .as("写模型（聚合）应随命令事务回滚，未持久化")
                .isZero();
        // 读模型无脏写 -- 回滚
        assertThat(readModelRepo.count())
                .as("读模型应无脏写（IN_TRANSACTION 投影写读模型后抛异常 -> 同事务回滚）")
                .isZero();
    }

    // ── 测试 app 装配（C2 生产 bean 手工装配，与 starter 同构） ───

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackages = {"com.orion.it.projection", "com.orion.jpa.entity", "com.orion.projection.jpa"})
    @EnableJpaRepositories(basePackages = {"com.orion.it.projection", "com.orion.jpa.repository"})
    static class TestApplication {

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

        /** Outbox 持久化 mock（本 IT 聚焦投影同事务回滚，Outbox 真实流程归 P0-* IT）。 */
        @Bean
        DomainEventBatchPublisher domainEventBatchPublisher() {
            return mock(DomainEventBatchPublisher.class);
        }

        @Bean
        DefaultDomainEventCollector domainEventCollector(DomainEventBatchPublisher batchPublisher,
                                                         InTransactionProjectionDispatcher dispatcher) {
            return new DefaultDomainEventCollector(batchPublisher, dispatcher);
        }

        @Bean
        RollbackService rollbackService(DomainEventCollector collector, RollbackAggregateRepository repo) {
            return new RollbackService(collector, repo);
        }

        @Bean
        AtomicBoolean projectionInvoked() {
            return new AtomicBoolean();
        }

        /**
         * 注册 IN_TRANSACTION 投影：写 ReadModelEntity 后抛异常（触发命令事务回滚）。
         * 经 LocalProjectionRegistrar（DomainProjectionRegistrar）register(..., IN_TRANSACTION)
         * 路由到 InTransactionProjectionDispatcher，由 beforeCommit 在命令事务内派发。
         */
        @Bean
        SmartInitializingSingleton rollbackProjectionRegistrar(LocalProjectionRegistrar registrar,
                                                                EntityManager entityManager,
                                                                AtomicBoolean projectionInvoked) {
            return () -> registrar.register(RollbackTestEvent.class, new Projection<RollbackTestEvent>() {
                @Override
                public void on(RollbackTestEvent event) {
                    projectionInvoked.set(true);  // 调用标记（证明投影执行，排除假绿）
                    // 命令事务内写读模型（经 EntityManager，同事务）
                    entityManager.persist(new ReadModelEntity(event.getId()));
                    // 抛异常 -> 命令事务回滚（写模型 + 读模型 + Outbox 一并回滚）
                    throw new RuntimeException("projection boom（C2 回滚 IT：触发命令事务回滚）");
                }

                @Override
                public String projectionName() {
                    return "RollbackTestProjection";
                }
            }, ProjectionDispatchPhase.IN_TRANSACTION);
        }
    }

    // ── 命令服务（@Transactional，模拟命令事务） ──────────────

    static class RollbackService {
        private final DomainEventCollector domainEventCollector;
        private final RollbackAggregateRepository repo;

        RollbackService(DomainEventCollector domainEventCollector, RollbackAggregateRepository repo) {
            this.domainEventCollector = domainEventCollector;
            this.repo = repo;
        }

        @Transactional
        public void doWork(String aggId) {
            RollbackAggregate agg = new RollbackAggregate(new TestAggregateId(aggId), "rollback-test");
            repo.save(agg);  // 持久化写模型（命令事务内）
            domainEventCollector.collectFrom(agg);  // 收集事件 -> beforeCommit 派发
        }
    }
}
