package com.orion.it.projection;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.event.core.integration.BrokerPosition;
import com.orion.event.core.integration.PositionedIntegrationEventData;
import com.orion.event.core.integration.SimpleBrokerPosition;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionCheckpoint;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.projection.ProjectionIntegrationEventDataHandler;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * C3a 红测①（invoker 三写同事务闭合）：received_event + read model + checkpoint 同事务回滚。
 *
 * <p>验证 C3a design baseline 硬约束：projection 写读模型 + checkpoint store 提交位点，
 * 均在 invoker @Transactional 内；checkpoint 写入后异常 -> 三写一起回滚。
 * 不能让 received_event 先于 checkpoint 单独成功。</p>
 *
 * <p><b>事后回归测试</b>（非 TDD RED->GREEN）：invoker 同事务行为已由 50017ae 实现，
 * 本测试为后补回归。替代证据：@Transactional(rollbackFor=Exception.class) + 真实 MySQL 事务边界验证。
 * 待用户批准一次性事后过程偏差豁免。</p>
 */
@SpringBootTest(classes = InvokerSameTransactionIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class InvokerSameTransactionIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Autowired
    IntegrationEventHandlerInvoker invoker;

    @Autowired
    ReceivedEventRepository receivedEventRepository;

    @Autowired
    CheckCountRepository checkCountRepository;

    @Autowired
    TestCheckpointRepository checkpointRepository;

    @Test
    @DisplayName("checkpoint 写入后异常 -> received_event + read model + checkpoint 三写同事务回滚")
    void checkpointWriteThenException_rollsBackAllThree() {
        // 构造投影：写读模型 via repository
        Projection<TestIntegrationEvent> projection = new Projection<>() {
            @Override
            public void on(TestIntegrationEvent event) {
                checkCountRepository.save(new CheckCountEntity(event.getId(), 1));
            }
            @Override
            public String projectionName() { return "TestProjection"; }
        };

        // 构造 checkpoint store：写 checkpoint entity（saveAndFlush 确保写入），然后抛异常
        AtomicBoolean checkpointCalled = new AtomicBoolean(false);
        ProjectionCheckpointStore checkpointStore = checkpoint -> {
            checkpointRepository.saveAndFlush(new TestCheckpointEntity(
                    checkpoint.getProjectionName(),
                    checkpoint.getShard(),
                    checkpoint.getLastProcessedPosition()));
            checkpointCalled.set(true);
            // 写入后抛异常 -> 事务回滚 -> received_event + read model + checkpoint 一起回滚
            throw new RuntimeException("checkpoint boom after write（C3a 三写同事务测试）");
        };

        // 注册 handler
        ProjectionIntegrationEventDataHandler<TestIntegrationEvent> handler =
                new ProjectionIntegrationEventDataHandler<>(projection, checkpointStore);
        invoker.registerEventDataHandler(TestIntegrationEvent.class, handler);

        // 构造 positioned IntegrationEventData
        TestIntegrationEvent payload = new TestIntegrationEvent();
        TestPositionedEventData eventData = new TestPositionedEventData(payload);

        // consume 抛异常
        assertThatThrownBy(() -> invoker.consume(eventData))
                .satisfies(ex -> {
                    boolean found = false;
                    for (Throwable t = ex; t != null; t = t.getCause()) {
                        if (t.getMessage() != null && t.getMessage().contains("checkpoint boom")) {
                            found = true; break;
                        }
                    }
                    assertThat(found).as("异常链应含 checkpoint boom").isTrue();
                });

        // checkpoint store 确实被调用并执行了 saveAndFlush
        assertThat(checkpointCalled).as("checkpoint store 应被调用").isTrue();

        // 三写同事务回滚验证：
        // ① received_event 未落库
        assertThat(receivedEventRepository.exists(invoker.getConsumerId(), payload.getId()))
                .as("received_event 应随事务回滚，未落库").isFalse();
        // ② read model 未落库
        assertThat(checkCountRepository.count())
                .as("read model 应随事务回滚，未落库").isZero();
        // ③ checkpoint 未落库（saveAndFlush 后抛异常 -> 同事务回滚 -> checkpoint 行回滚）
        assertThat(checkpointRepository.count())
                .as("checkpoint 应随事务回滚，未落库（saveAndFlush 后异常 -> 同事务回滚）").isZero();
    }

    @Test
    @DisplayName("缺位点 fail-fast：非 PositionedIntegrationEventData -> 抛异常 + 回滚 + 投影未执行")
    void nonPositionedEnvelope_failsFast() {
        AtomicBoolean projectionInvoked = new AtomicBoolean(false);
        Projection<TestIntegrationEvent> projection = new Projection<>() {
            @Override
            public void on(TestIntegrationEvent event) {
                projectionInvoked.set(true);
                checkCountRepository.save(new CheckCountEntity(event.getId(), 1));
            }
            @Override
            public String projectionName() { return "TestProjection"; }
        };
        ProjectionCheckpointStore checkpointStore = checkpoint -> {};
        ProjectionIntegrationEventDataHandler<TestIntegrationEvent> handler =
                new ProjectionIntegrationEventDataHandler<>(projection, checkpointStore);
        invoker.registerEventDataHandler(TestIntegrationEvent.class, handler);

        // 非 positioned 的 IntegrationEventData
        TestIntegrationEvent payload = new TestIntegrationEvent();
        IntegrationEventData<TestIntegrationEvent> nonPositioned = new IntegrationEventData<>() {
            @Override public String getEventId() { return payload.getId(); }
            @Override public Instant getTimestamp() { return Instant.now(); }
            @Override public String getTopic() { return "test-topic"; }
            @Override public TestIntegrationEvent getPayload() { return payload; }
            @Override public Class<TestIntegrationEvent> getType() { return TestIntegrationEvent.class; }
        };

        assertThatThrownBy(() -> invoker.consume(nonPositioned))
                .satisfies(ex -> {
                    boolean found = false;
                    for (Throwable t = ex; t != null; t = t.getCause()) {
                        if (t.getMessage() != null && t.getMessage().contains("fail-fast")) {
                            found = true; break;
                        }
                    }
                    assertThat(found).as("应缺位点 fail-fast").isTrue();
                });

        // 投影未被调用（fail-fast 先于 projection.on()）
        assertThat(projectionInvoked).as("投影不应被执行（fail-fast 先于 projection.on）").isFalse();
        // received_event + read model 回滚
        assertThat(receivedEventRepository.exists(invoker.getConsumerId(), payload.getId()))
                .as("received_event 应随 fail-fast 回滚").isFalse();
        assertThat(checkCountRepository.count())
                .as("read model 应随 fail-fast 回滚").isZero();
    }

    // --- TestApplication ---

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackages = {"com.orion.it.projection", "com.orion.jpa.entity", "com.orion.projection.jpa"})
    @EnableJpaRepositories(basePackages = {"com.orion.it.projection", "com.orion.jpa.repository", "com.orion.projection.jpa"})
    static class TestApplication {
        @Bean
        IntegrationEventHandlerInvoker integrationEventHandlerInvoker(ReceivedEventRepository repo) {
            return new IntegrationEventHandlerInvoker(repo, "projection-consumer");
        }
        @Bean
        ReceivedEventRepository receivedEventRepository(com.orion.jpa.repository.ReceivedEventJpaRepository jpaRepo) {
            return new com.orion.jpa.repository.JpaReceivedEventRepository(jpaRepo);
        }
    }

    // --- Test fixtures (top-level for JPA scanning) ---

    static class TestIntegrationEvent extends com.orion.core.event.integration.IntegrationEvent {
        TestIntegrationEvent() { super(); }
    }

    static class TestPositionedEventData implements PositionedIntegrationEventData<TestIntegrationEvent> {
        private final TestIntegrationEvent payload;
        TestPositionedEventData(TestIntegrationEvent payload) { this.payload = payload; }
        @Override public BrokerPosition getBrokerPosition() {
            return SimpleBrokerPosition.kafka("test-topic", 0, 42L);
        }
        @Override public String getEventId() { return payload.getId(); }
        @Override public Instant getTimestamp() { return Instant.now(); }
        @Override public String getTopic() { return "test-topic"; }
        @Override public TestIntegrationEvent getPayload() { return payload; }
        @Override public Class<TestIntegrationEvent> getType() { return TestIntegrationEvent.class; }
    }
}
