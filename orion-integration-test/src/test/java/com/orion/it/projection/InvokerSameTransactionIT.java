package com.orion.it.projection;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.ReceivedEventRepository;
import com.orion.event.core.integration.BrokerPosition;
import com.orion.event.core.integration.IntegrationEventDataHandler;
import com.orion.event.core.integration.SimpleBrokerPosition;
import com.orion.event.core.integration.PositionedIntegrationEventData;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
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
 * C3a 红测①（invoker 同事务闭合）：envelope-aware handler 异常 -> received_event + read model + checkpoint 同事务回滚。
 *
 * <p>验证 C3a design baseline 硬约束：received_event 先于 envelope-aware handler 执行（invoker consume 内），
 * handler 异常 -> @Transactional 回滚 -> received_event 未落库。不能让 received_event 先于 checkpoint 单独成功。</p>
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

    @Test
    @DisplayName("envelope-aware handler 异常 -> received_event + read model 同事务回滚（不落库）")
    void handlerFailure_rollsBackReceivedEvent() {
        // 注册一个会抛异常的 envelope-aware handler（命名类，确保 ClassKit 解析泛型正确）
        ThrowingEnvelopeHandler handler = new ThrowingEnvelopeHandler(checkCountRepository);
        invoker.registerEventDataHandler(handler);

        // 构造 positioned IntegrationEventData
        TestIntegrationEvent payload = new TestIntegrationEvent();
        TestPositionedEventData eventData = new TestPositionedEventData(payload);

        // consume 抛异常（handler 异常传播 -> @Transactional 回滚）
        assertThatThrownBy(() -> invoker.consume(eventData))
                .hasMessageContaining("projection boom");

        // handler 确实执行了
        assertThat(handler.invoked).as("envelope-aware handler 应被执行").isTrue();

        // received_event 未落库（回滚）-- 红测核心断言
        assertThat(receivedEventRepository.exists(invoker.getConsumerId(), payload.getId()))
                .as("received_event 应随事务回滚，未落库")
                .isFalse();

        // read model 也未落库（回滚）
        assertThat(checkCountRepository.count())
                .as("read model 应随事务回滚，未落库")
                .isZero();
    }

    // --- TestApplication ---

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackages = {
            "com.orion.it.projection",
            "com.orion.jpa.entity"
    })
    @EnableJpaRepositories(basePackages = {
            "com.orion.it.projection",
            "com.orion.jpa.repository"
    })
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

    // --- Test fixtures ---

    /** 会抛异常的 envelope-aware handler（命名类，ClassKit 解析泛型 = TestIntegrationEvent）。 */
    static class ThrowingEnvelopeHandler implements IntegrationEventDataHandler<TestIntegrationEvent> {
        final CheckCountRepository repo;
        boolean invoked = false;

        ThrowingEnvelopeHandler(CheckCountRepository repo) { this.repo = repo; }

        @Override
        public void handle(IntegrationEventData<TestIntegrationEvent> eventData) {
            invoked = true;
            repo.save(new CheckCountEntity("test-evt-1", 1));
            throw new RuntimeException("projection boom（C3a 同事务闭合测试）");
        }
    }

    /** 测试用 IntegrationEvent。 */
    static class TestIntegrationEvent extends com.orion.core.event.integration.IntegrationEvent {
        TestIntegrationEvent() { super(); }
    }

    /** PositionedIntegrationEventData 测试实现。 */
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
