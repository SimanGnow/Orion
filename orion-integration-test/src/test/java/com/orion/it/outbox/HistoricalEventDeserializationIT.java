package com.orion.it.outbox;

import com.orion.core.event.data.IntegrationEventData;
import com.orion.core.outbox.OutboxEventEntity;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.service.JpaOutboxEventMapper;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * GA-4 验收 ②(d)：历史事件 {@code event_type=NULL} 反序列化——{@code event_class} 回退路径。
 *
 * <p>P2-4（V2_0_0_050 schema 迁移）：outbox_event 表新增 {@code event_kind}（DOMAIN/INTEGRATION 枚举列，
 * 替代旧 event_type 枚举）、{@code event_type}（业务事件类型字符串，替代 className 做反序列化路由）、
 * {@code schema_version} 列。既有库升级后，历史行的 {@code event_type=NULL}（迁移脚本不回填），
 * 读优先 {@code event_type} 经 {@code EventTypeRegistry} 解析；{@code event_type} 为空或 registry 缺席时
 * 回退 {@code event_class} 直接反射加载（{@code Class.forName} + {@code GsonKit.fromJson}）。
 *
 * <p><b>验收链路</b>（[09-P2-4 §GA-4 ②(d)]、[acceptance/p2-4-event-type-registry-flyway.md]）：
 * <ul>
 *   <li>① 历史 outbox 行（post-V2_0_0_050 schema：{@code event_kind=INTEGRATION}、{@code event_type=NULL}、
 *       {@code event_class=FQCN}）经 {@link OutboxEventRepository#findById} 检索成功</li>
 *   <li>② {@link JpaOutboxEventMapper}（registry=null → 纯 {@code event_class} 回退）反序列化成功</li>
 *   <li>③ 反序列化结果是 {@link IntegrationEventData}，payload 非 null</li>
 *   <li>④ payload 是 {@link TestRecoveredIntegrationEvent} 实例（{@code Class.forName(eventClass)} 加载正确类型）</li>
 *   <li>⑤ {@code payload.getTopic()} 返回 JSON 中的 "test.recovered"（{@code GsonKit.fromJson} 字段映射正确）</li>
 * </ul>
 *
 * <p><b>历史行兼容语义</b>：既有库从 1.x 升级到 2.0-GA 后，存量 outbox 行的 {@code event_type} 列为 NULL
 * （迁移脚本仅加列不回填）。读路径必须回退 {@code event_class} 反射加载——否则历史行加载即炸，
 * 补偿调度无法处理存量失败事件。本 IT 用真 MySQL（非 H2——H2 JSON 列双编码，见 GA-1 教训）验证此路径。
 */
@SuppressWarnings("deprecation") // GA-4 ②(d)：com.orion.core.outbox.OutboxEventEntity 已 @Deprecated（P1-3 迁移到 com.orion.outbox.core.port），com.orion.core.event.data.IntegrationEventData 已 @Deprecated（P1-4）；此处刻意验证旧类型仍可用
@DisplayName("GA-4 ②(d) 历史事件 event_type=NULL 反序列化——event_class 回退路径")
@SpringBootTest(classes = HistoricalEventDeserializationIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class HistoricalEventDeserializationIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackages = "com.orion.outbox.jpa.entity")
    @EnableJpaRepositories(basePackages = "com.orion.outbox.jpa.repository")
    static class TestApplication {
    }

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @AfterEach
    void cleanup() {
        outboxEventRepository.deleteAll();
    }

    /**
     * ②(d)：历史行 {@code event_type=NULL} 经 {@code event_class} 回退路径反序列化成功。
     *
     * <p>构造 post-V2_0_0_050 schema 的历史行（{@code event_kind=INTEGRATION}、{@code event_type=NULL}、
     * {@code event_class=TestRecoveredIntegrationEvent.FQCN}），用 {@code new JpaOutboxEventMapper()}（registry=null
     * → 纯 {@code event_class} 回退）反序列化，验证：
     * <ul>
     *   <li>结果非 null</li>
     *   <li>payload 是 {@link TestRecoveredIntegrationEvent} 实例</li>
     *   <li>{@code payload.getTopic()} 返回 JSON 中的 "test.recovered"</li>
     * </ul>
     */
    @Test
    void historicalRow_nullEventType_deserializesViaEventClassFallback() {
        // ① 构造历史行：event_kind=INTEGRATION, event_type=NULL, event_class=FQCN, event_data=JSON
        String historicalEventData = """
                {"id":"hist-evt-1","topic":"test.recovered","raisedAt":"2026-01-01T00:00:00Z"}""";

        OutboxEvent historicalRow = new OutboxEvent();
        historicalRow.setEventId("hist-evt-1");
        historicalRow.setEventClass(TestRecoveredIntegrationEvent.class.getName());
        historicalRow.setEventData(historicalEventData);
        historicalRow.setEventKind(OutboxEventEntity.EventType.INTEGRATION);
        historicalRow.setEventTypeName(null); // 历史行 event_type=NULL——触发 event_class 回退
        historicalRow.setState(OutboxEventEntity.EventState.FAILED);
        historicalRow.setRetryCount(0);
        historicalRow.setMaxRetries(3);
        historicalRow.setRaisedAt(Instant.now());
        historicalRow.setSchemaVersion(1);

        OutboxEvent saved = outboxEventRepository.saveAndFlush(historicalRow);

        // ② 检索历史行
        OutboxEvent loaded = outboxEventRepository.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getEventTypeName())
                .as("历史行 event_type 应为 NULL（触发 event_class 回退路径）")
                .isNull();

        // ③ 反序列化（registry=null → event_class 回退：Class.forName + GsonKit.fromJson）
        Object result = new JpaOutboxEventMapper().mapToEventData(loaded);

        // ④ 结果非 null，是 IntegrationEventData
        assertThat(result)
                .as("event_class 回退路径应反序列化成功（结果非 null）")
                .isNotNull()
                .isInstanceOf(IntegrationEventData.class);

        // ⑤ payload 是 TestRecoveredIntegrationEvent 实例（Class.forName 加载正确类型）
        IntegrationEventData<?> eventData = (IntegrationEventData<?>) result;
        Object payload = eventData.getPayload();
        assertThat(payload)
                .as("payload 应为 TestRecoveredIntegrationEvent 实例（Class.forName 加载正确类型）")
                .isInstanceOf(TestRecoveredIntegrationEvent.class);

        // ⑥ payload.getTopic() 返回 JSON 中的 "test.recovered"（GsonKit.fromJson 字段映射正确）
        TestRecoveredIntegrationEvent recovered = (TestRecoveredIntegrationEvent) payload;
        assertThat(recovered.getTopic())
                .as("payload.getTopic() 应返回 JSON 中的 test.recovered")
                .isEqualTo("test.recovered");
    }
}
