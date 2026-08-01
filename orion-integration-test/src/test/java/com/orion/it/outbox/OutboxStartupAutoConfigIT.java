package com.orion.it.outbox;

import com.orion.event.bus.DomainEventBus;
import com.orion.event.bus.EventBus;
import com.orion.event.bus.IntegrationEventBus;
import com.orion.event.core.delivery.Channel;
import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.outbox.jpa.config.OutboxJpaAutoConfig;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.repository.WorkerRegistryRepository;
import com.orion.test.eventbus.FakeDomainEventBus;
import com.orion.test.eventbus.FakeIntegrationEventBus;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.sql.init.SqlInitializationAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P1-2/P1-3 IT: 通过 {@link OutboxJpaAutoConfig} 真实 bean 路径验证 kill -9 重启场景的「5s 内重新发布」承诺。
 * <p>
 * 测试流程：
 * <ol>
 *   <li>{@code data.sql} 在 Hibernate 建表后注入：predecessor worker_registry 行（exited_at=null）+ 一行 PROCESSING outbox</li>
 *   <li>Spring 上下文正常启动；{@code CompensationStartupRecovery} 通过 {@code @EventListener(ApplicationReadyEvent)}
 *       自动触发——这是 P1-3 重构后的标准事务路径，不依赖 @PostConstruct + @Transactional 的不可靠组合</li>
 *   <li>Listener 内部：先用显式 {@code TransactionTemplate} 跑「注册自身 + 回放 + 标记 predecessor exited_at」，
 *       再调 {@code eventCompensator.compensate}（与 scheduler 同一入口）</li>
 *   <li>compensate 中 findNextRetry 把回放后的 FAILED 行作为候选 → claim → publish → markSucceed</li>
 * </ol>
 * <p>
 * 断言（5s 上限）：FakeIntegrationEventBus 收到事件 + outbox 状态 SUCCEED + worker_registry 状态更新到位。
 */
@SpringBootTest(classes = OutboxStartupAutoConfigIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "spring.jpa.defer-datasource-initialization=true",
        "spring.sql.init.mode=always",
        "spring.sql.init.data-locations=classpath:p0-4-startup-recovery-seed.sql",
        // 关掉常规 scheduler，确保「5s 内发布」只能来自启动期立即 compensate（消除调度兜底干扰）
        "orion.outbox.scheduler.enabled=false"
})
class OutboxStartupAutoConfigIT {

    private static final String PREDECESSOR_WORKER_ID = "startup-it-host#predecessor";
    private static final String FIXED_HOSTNAME = "startup-it-host";
    private static final String CURRENT_WORKER_ID = FIXED_HOSTNAME + "#current";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class,
            SqlInitializationAutoConfiguration.class,
            OutboxJpaAutoConfig.class
    })
    static class TestApplication {

        @Bean
        FakeIntegrationEventBus integrationEventBusBean() {
            return new FakeIntegrationEventBus();
        }

        @Bean
        FakeDomainEventBus domainEventBusBean() {
            return new FakeDomainEventBus();
        }

        /**
         * OutboxJpaAutoConfig 的 jpaEventCompensator 通过 @ConditionalOnBean(EventBus.class) 装配，
         * 因此必须在 TestApplication 提供 EventBus 顶层 bean。
         */
        @Bean
        EventBus eventBus(FakeDomainEventBus domain, FakeIntegrationEventBus integration) {
            return new EventBus() {
                @Override
                public DomainEventBus domain() {
                    return domain;
                }

                @Override
                public IntegrationEventBus integration() {
                    return integration;
                }
            };
        }

        /**
         * 固定 worker_id / hostname：与 data.sql 中的 predecessor 同 hostname，
         * 但 worker_id 不同（'#current' vs '#predecessor'），让回放逻辑能匹配预期。
         */
        @Bean
        WorkerIdGenerator workerIdGenerator() {
            return new WorkerIdGenerator() {
                @Override public String currentWorkerId() { return CURRENT_WORKER_ID; }
                @Override public String currentHostname() { return FIXED_HOSTNAME; }
            };
        }
    }

    @Autowired
    private OutboxEventRepository outboxRepository;

    @Autowired
    private WorkerRegistryRepository workerRegistryRepository;

    @Autowired
    private FakeIntegrationEventBus integrationBus;

    @Test
    void killDashNinePredecessorIsRecoveredAndRepublishedWithinFiveSeconds() {
        // ApplicationReadyEvent 已经在上下文初始化完成时触发；
        // CompensationStartupRecovery 的 listener 同步跑了回放 + compensate；
        // Awaitility 仅作为防御性边界（实际通常 ms 级完成）
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> {
                    assertThat(integrationBus.size())
                            .as("回放后的 FAILED 行应在 5s 内通过 EventBus 重新发布")
                            .isEqualTo(1);

                    OutboxEvent row = outboxRepository.findByEventIdAndChannel(
                            "evt-startup-recovered", Channel.DISTRIBUTED);
                    assertThat(row.getState()).isEqualTo(EventState.SUCCEED);
                    assertThat(row.getWorkerId()).isEqualTo(CURRENT_WORKER_ID);
                    assertThat(row.getProcessedAt()).isNotNull();
                });

        // worker_registry 状态验证
        assertThat(workerRegistryRepository.findById(CURRENT_WORKER_ID))
                .as("当前实例已注册到 worker_registry")
                .isPresent();
        assertThat(workerRegistryRepository.findById(PREDECESSOR_WORKER_ID).orElseThrow().getExitedAt())
                .as("predecessor 已被标记 exited_at，避免下次启动重复回放")
                .isNotNull();
    }
}
