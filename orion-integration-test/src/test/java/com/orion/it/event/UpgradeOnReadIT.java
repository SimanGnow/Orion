package com.orion.it.event;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.api.event.data.DomainEventEnvelope;
import com.orion.core.event.DomainEvent;
import com.orion.event.core.delivery.Channel;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.jpa.GenericDomainEventData;
import com.orion.jpa.entity.DomainEventRecord;
import com.orion.jpa.repository.DomainEventRecordRepository;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import com.orion.outbox.jpa.service.JpaOutboxEventMapper;
import org.junit.jupiter.api.BeforeEach;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P2-10：持久化读路径 upgrade-on-read 端到端（真 MySQL）。
 *
 * <p>验证「历史 v1 行（{@code schema_version=1}）→ 读取时经 {@link EventTypeRegistry#resolveForRead} 升级链
 * 升到最新版本 → 按 v2 类反序列化」在两条生产读路径成立：outbox 补偿读（{@link JpaOutboxEventMapper}）与
 * event_record 事件溯源加载（{@link GenericDomainEventData#fromRecord}）。第三例验证未注册 FQCN 事件
 * <b>不</b>升级（opt-in，向后兼容）。事件经 v1 类落 MySQL、读回后断言升级为 v2。</p>
 */
@SpringBootTest(classes = UpgradeOnReadIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class UpgradeOnReadIT {

    static final String ORDER_TYPE = "p2-registered.order.created";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackages = {"com.orion.outbox.jpa.entity", "com.orion.jpa.entity"})
    @EnableJpaRepositories(basePackages = {"com.orion.outbox.jpa.repository", "com.orion.jpa.repository"})
    static class TestApp {
    }

    @Autowired
    private OutboxEventRepository outboxRepository;
    @Autowired
    private DomainEventRecordRepository eventRecordRepository;

    /** 注册 v1/v2 + v1→v2 升级器；key = @RegisteredEvent 逻辑类型（持久化写入端直接落库）。 */
    private EventTypeRegistry registry;

    @BeforeEach
    void setUp() {
        outboxRepository.deleteAll();
        eventRecordRepository.deleteAll();

        EventUpgrader addCurrency = new EventUpgrader() {
            @Override
            public String eventType() {
                return ORDER_TYPE;
            }

            @Override
            public int fromVersion() {
                return 1;
            }

            @Override
            public String upgrade(String json) {
                JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
                obj.addProperty("currency", "CNY");
                return obj.toString();
            }
        };
        DefaultEventTypeRegistry reg = new DefaultEventTypeRegistry(List.of(), new EventUpgraderFactory(List.of(addCurrency)));
        reg.register(ORDER_TYPE, 1, OrderV1.class);
        reg.register(ORDER_TYPE, 2, OrderV2.class);
        this.registry = reg;
    }

    @Test
    void outboxStoredV1IsUpgradedToLatestV2OnRead() {
        OrderV1 v1 = new OrderV1("o1");
        outboxRepository.saveAndFlush(new OutboxEvent(wrap(v1, "agg-outbox-1")));

        OutboxEvent loaded = outboxRepository.findByEventIdAndChannel(v1.getId(), Channel.LOCAL);
        assertThat(loaded.getEventTypeName()).isEqualTo(ORDER_TYPE);
        assertThat(loaded.getSchemaVersion()).isEqualTo(1);
        Object data = new JpaOutboxEventMapper(registry).mapToEventData(loaded);

        DomainEvent payload = (DomainEvent) ((DomainEventEnvelope<?>) data).getPayload();
        assertThat(payload).isInstanceOf(OrderV2.class);
        assertThat(((OrderV2) payload).orderId).isEqualTo("o1");
        assertThat(((OrderV2) payload).currency).as("v1→v2 升级器补入 currency").isEqualTo("CNY");
    }

    @Test
    void eventRecordStoredV1IsUpgradedToLatestV2OnRead() {
        OrderV1 v1 = new OrderV1("o2");
        eventRecordRepository.saveAndFlush(new DomainEventRecord(wrap(v1, "agg-record-1")));

        DomainEventRecord loaded = eventRecordRepository.findByAggregateId("agg-record-1").get(0);
        assertThat(loaded.getEventType()).isEqualTo(ORDER_TYPE);
        assertThat(loaded.getSchemaVersion()).isEqualTo(1);
        DomainEventEnvelope<?> data = GenericDomainEventData.fromRecord(loaded, registry);

        assertThat(data.getPayload()).isInstanceOf(OrderV2.class);
        assertThat(((OrderV2) data.getPayload()).orderId).isEqualTo("o2");
        assertThat(((OrderV2) data.getPayload()).currency).isEqualTo("CNY");
    }

    @Test
    void unregisteredEventTypeIsNotUpgraded() {
        // opt-in：PlainEvent 的 FQCN 未注册为逻辑类型 → latestVersion 空 → 不升级、按存储类反序列化
        PlainEvent e = new PlainEvent("keep");
        outboxRepository.saveAndFlush(new OutboxEvent(wrap(e, "agg-plain-1")));

        Object data = new JpaOutboxEventMapper(registry)
                .mapToEventData(outboxRepository.findByEventIdAndChannel(e.getId(), Channel.LOCAL));

        assertThat(((DomainEventEnvelope<?>) data).getPayload()).isInstanceOf(PlainEvent.class);
        assertThat(((PlainEvent) ((DomainEventEnvelope<?>) data).getPayload()).name).isEqualTo("keep");
    }

    private static DomainEventEnvelope<DomainEvent> wrap(DomainEvent event, String arId) {
        return new DomainEventEnvelope<>() {
            @Override
            public String getEventId() {
                return event.getId();
            }

            @Override
            public DomainEvent getPayload() {
                return event;
            }

            @Override
            public String getArId() {
                return arId;
            }

            @Override
            public Instant getTimestamp() {
                return event.getRaisedAt();
            }
        };
    }

    // ---------- 测试事件：v1/v2 同逻辑类型多版本注册；PlainEvent 未注册 ----------

    @RegisteredEvent(type = ORDER_TYPE, version = 1)
    public static class OrderV1 extends DomainEvent {
        public String orderId;

        public OrderV1() {
        }

        public OrderV1(String orderId) {
            this.orderId = orderId;
        }
    }

    @RegisteredEvent(type = ORDER_TYPE, version = 2)
    public static class OrderV2 extends DomainEvent {
        public String orderId;
        public String currency;

        public OrderV2() {
        }
    }

    public static class PlainEvent extends DomainEvent {
        public String name;

        public PlainEvent() {
        }

        public PlainEvent(String name) {
            this.name = name;
        }
    }
}
