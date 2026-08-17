package com.orion.it.outbox;

import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.delivery.OutboxDelivery;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.transport.EventTransport;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.port.OutboxDeliveryReader;
import com.orion.outbox.core.port.OutboxDeliveryWriter;
import com.orion.outbox.core.port.WorkerIdGenerator;
import com.orion.outbox.jpa.config.OutboxJpaAutoConfig;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.reader.JpaOutboxDeliveryReader;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.repository.WorkerRegistryRepository;
import com.orion.outbox.jpa.writer.JpaOutboxDeliveryWriter;
import com.orion.outbox.core.service.DefaultOutboxChannelPublisher;
import com.orion.starter.autoconfigure.OrionAutoConfig;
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
import org.springframework.context.ApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 使用真实自动配置验证 kill -9 场景下的启动恢复。
 *
 * <p>恢复过程调用与定时重试相同的仅快照补偿拓扑：
 * 候选行 → 租约认领 → 快照读取器 → 通道 publisher → 精确键状态变更。</p>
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
            OrionAutoConfig.class,
            OutboxJpaAutoConfig.class
    })
    static class TestApplication {

        /** 固定 worker_id / hostname，让回放逻辑匹配 seed 中的 predecessor。 */
        @Bean
        WorkerIdGenerator workerIdGenerator() {
            return new WorkerIdGenerator() {
                @Override public String currentWorkerId() { return CURRENT_WORKER_ID; }
                @Override public String currentHostname() { return FIXED_HOSTNAME; }
            };
        }

        @Bean
        RecordingNeutralBroker recordingNeutralBroker() {
            return new RecordingNeutralBroker();
        }
    }

    @Autowired
    private OutboxEventRepository outboxRepository;

    @Autowired
    private WorkerRegistryRepository workerRegistryRepository;

    @Autowired
    private RecordingNeutralBroker channelPublisher;

    @Autowired
    private OutboxDeliveryWriter outboxDeliveryWriter;

    @Autowired
    private OutboxDeliveryReader outboxDeliveryReader;

    @Autowired
    private OutboxChannelPublisher outboxChannelPublisher;

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void killDashNinePredecessorIsRecoveredAndRepublishedWithinFiveSeconds() {
        assertThat(outboxDeliveryWriter).isInstanceOf(JpaOutboxDeliveryWriter.class);
        assertThat(outboxDeliveryReader).isInstanceOf(JpaOutboxDeliveryReader.class);
        assertThat(outboxChannelPublisher).isInstanceOf(DefaultOutboxChannelPublisher.class);
        assertThat(applicationContext.getBeansOfType(ReceiptAwareEventExecutor.class))
                .as("distributed-only startup keeps the LOCAL_FIRST receipt dependency optional")
                .isEmpty();

        // ApplicationReadyEvent 已经在上下文初始化完成时触发；Awaitility 仅作防御性边界。
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> {
                    assertThat(channelPublisher.deliveries)
                            .as("回放后的 FAILED 行应在 5s 内通过 snapshot channel publisher 重新发布")
                            .hasSize(1);

                    OutboxEvent row = outboxRepository.findByEventIdAndChannel(
                            "evt-startup-recovered", Channel.DISTRIBUTED);
                    assertThat(row.getState()).isEqualTo(EventState.SUCCEED);
                    assertThat(row.getWorkerId()).isEqualTo(CURRENT_WORKER_ID);
                    assertThat(row.getProcessedAt()).isNotNull();
                });

        assertThat(workerRegistryRepository.findById(CURRENT_WORKER_ID))
                .as("当前实例已注册到 worker_registry")
                .isPresent();
        assertThat(workerRegistryRepository.findById(PREDECESSOR_WORKER_ID).orElseThrow().getExitedAt())
                .as("predecessor 已被标记 exited_at，避免下次启动重复回放")
                .isNotNull();
    }

    static final class RecordingNeutralBroker implements EventTransport {
        private final List<OutboxDelivery> deliveries = new ArrayList<>();

        @Override
        public void send(OutboxDelivery delivery) {
            deliveries.add(delivery);
        }

        @Override
        public String transportTarget() {
            return "kafka";
        }
    }
}
