package com.orion.it.event;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.application.annotation.Subscribe;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.IntegrationHandler;
import com.orion.jpa.repository.JpaReceivedEventRepository;
import com.orion.jpa.repository.ReceivedEventJpaRepository;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P2-7：消费幂等「每 consumer 一次」端到端（真 MySQL + JPA + {@link IntegrationEventHandlerInvoker}）。
 *
 * <ul>
 *   <li>同一 {@code (consumer_id, event_id)} 第二次消费被幂等跳过（复合唯一约束冲突 → invoker 捕获 DataIntegrityViolation）；</li>
 *   <li>不同 {@code consumer_id} 消费同一 event 各自成功（不再被单列唯一索引阻塞）。</li>
 * </ul>
 */
@SpringBootTest(classes = ReceivedEventIdempotencyIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class ReceivedEventIdempotencyIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackages = "com.orion.jpa.entity")
    @EnableJpaRepositories(basePackages = "com.orion.jpa.repository")
    static class TestApplication {
        @Bean
        JpaReceivedEventRepository jpaReceivedEventRepository(ReceivedEventJpaRepository jpaRepository) {
            return new JpaReceivedEventRepository(jpaRepository);
        }
    }

    @Autowired
    private JpaReceivedEventRepository repository;

    @Test
    void sameConsumerSecondConsumeIsIdempotentlySkipped() {
        IdemEventData data = new IdemEventData(new IdemEvent());

        CountingHandler handler = new CountingHandler();
        IntegrationEventHandlerInvoker invokerA = new IntegrationEventHandlerInvoker(repository, "consumer-A");
        invokerA.registerHandler(handler);

        invokerA.consume(data);
        invokerA.consume(data); // 同 (consumer-A, event) 第二次 → 复合唯一冲突 → 幂等跳过

        assertThat(handler.count.get()).isEqualTo(1);
    }

    @Test
    void differentConsumersEachConsumeSameEventOnce() {
        IdemEventData data = new IdemEventData(new IdemEvent());

        CountingHandler handlerA = new CountingHandler();
        CountingHandler handlerB = new CountingHandler();
        IntegrationEventHandlerInvoker invokerA = new IntegrationEventHandlerInvoker(repository, "consumer-A");
        IntegrationEventHandlerInvoker invokerB = new IntegrationEventHandlerInvoker(repository, "consumer-B");
        invokerA.registerHandler(handlerA);
        invokerB.registerHandler(handlerB);

        invokerA.consume(data);
        invokerB.consume(data); // 不同 consumer 同 event → 各消费一次

        assertThat(handlerA.count.get()).isEqualTo(1);
        assertThat(handlerB.count.get()).isEqualTo(1);
    }

    // ---------- 测试用 IntegrationEvent + Data + Handler ----------

    @Subscribe("p2-7-idem-topic")
    public static class IdemEvent extends IntegrationEvent {
    }

    public static class IdemEventData implements IntegrationEventData<IdemEvent> {
        private final IdemEvent payload;

        IdemEventData(IdemEvent payload) {
            this.payload = payload;
        }

        @Override
        public String getEventId() {
            return payload.getId();
        }

        @Override
        public IdemEvent getPayload() {
            return payload;
        }

        @Override
        public Instant getTimestamp() {
            return Instant.now();
        }

        @Override
        public String getTopic() {
            return payload.getTopic();
        }

        @Override
        public Class<IdemEvent> getType() {
            return IdemEvent.class;
        }
    }

    public static class CountingHandler implements IntegrationHandler<IdemEvent> {
        final AtomicInteger count = new AtomicInteger();

        @Override
        public void handle(IdemEvent integrationEvent) {
            count.incrementAndGet();
        }
    }
}
