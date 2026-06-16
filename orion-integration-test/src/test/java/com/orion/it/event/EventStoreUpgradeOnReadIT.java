package com.orion.it.event;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.core.event.DomainEvent;
import com.orion.core.event.EventStore;
import com.orion.core.event.data.DomainEventData;
import com.orion.event.core.registry.DefaultEventTypeRegistry;
import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.EventUpgrader;
import com.orion.event.core.registry.EventUpgraderFactory;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.jpa.config.OrionJpaAutoConfig;
import com.orion.jpa.entity.DomainEventRecord;
import com.orion.jpa.repository.DomainEventRecordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P2-10 review followup [P2]：event_record 加载经<b>生产装配链</b> upgrade-on-read 端到端（真 MySQL）。
 *
 * <p>区别于 {@link UpgradeOnReadIT} 直接调 {@code GenericDomainEventData.fromRecord(record, registry)}：本 IT
 * {@code @Import(OrionJpaAutoConfig)} 让 {@code jpaDomainEventStore} bean 经 {@code ObjectProvider<EventTypeRegistry>}
 * 注入真实 registry，再 autowire {@link EventStore} 用 {@code load(arId)} 走完整读路径，坐实「autoconfig 注入 registry
 * → EventStore.load 升级」的生产装配。复用 {@link UpgradeOnReadIT} 的 v1/v2/Plain 事件类。</p>
 */
@SpringBootTest(classes = EventStoreUpgradeOnReadIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        // example-bootstrap 的 application.yaml（test cp 上）设了 orion.jpa.domain-repository=com.orion.example，
        // 会让 OrionJpaAutoConfig 的 DomainRepositoryConfig 扫描 example 领域仓储（需 DomainEventCollector）。
        // 本 IT 只验事件存储装配，指向无仓储的包以隔离该业务领域扫描。
        "orion.jpa.domain-repository=com.orion.it.event.norepository"
})
class EventStoreUpgradeOnReadIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @Import(OrionJpaAutoConfig.class) // 生产装配：jpaDomainEventStore(repository, ObjectProvider<EventTypeRegistry>) + jpa 实体/仓储扫描
    static class TestApp {
        /** 真实 EventTypeRegistry bean → 被 OrionJpaAutoConfig 的 jpaDomainEventStore 经 ObjectProvider 注入。 */
        @Bean
        EventTypeRegistry eventTypeRegistry() {
            EventUpgrader addCurrency = new EventUpgrader() {
                @Override
                public String eventType() {
                    return UpgradeOnReadIT.OrderV1.class.getName();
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
            reg.register(UpgradeOnReadIT.OrderV1.class.getName(), 1, UpgradeOnReadIT.OrderV1.class);
            reg.register(UpgradeOnReadIT.OrderV1.class.getName(), 2, UpgradeOnReadIT.OrderV2.class);
            return reg;
        }
    }

    @Autowired
    private EventStore eventStore;
    @Autowired
    private DomainEventRecordRepository recordRepository;

    @BeforeEach
    void setUp() {
        recordRepository.deleteAll();
    }

    @Test
    void eventRecordUpgradedToV2ViaWiredEventStoreLoad() {
        UpgradeOnReadIT.OrderV1 v1 = new UpgradeOnReadIT.OrderV1("o-es");
        recordRepository.saveAndFlush(new DomainEventRecord(wrap(v1, "agg-es-1"))); // event_type=v1 FQCN, schema_version=1

        List<DomainEventData<?>> loaded = eventStore.load("agg-es-1");

        assertThat(loaded).hasSize(1);
        assertThat(loaded.get(0).getPayload()).as("经 autoconfig 注入 registry 的 EventStore.load 升级").isInstanceOf(UpgradeOnReadIT.OrderV2.class);
        assertThat(((UpgradeOnReadIT.OrderV2) loaded.get(0).getPayload()).currency).isEqualTo("CNY");
    }

    @Test
    void unregisteredEventTypeNotUpgradedViaWiredEventStoreLoad() {
        UpgradeOnReadIT.PlainEvent e = new UpgradeOnReadIT.PlainEvent("keep");
        recordRepository.saveAndFlush(new DomainEventRecord(wrap(e, "agg-es-2")));

        List<DomainEventData<?>> loaded = eventStore.load("agg-es-2");

        assertThat(loaded).hasSize(1);
        assertThat(loaded.get(0).getPayload()).isInstanceOf(UpgradeOnReadIT.PlainEvent.class);
        assertThat(((UpgradeOnReadIT.PlainEvent) loaded.get(0).getPayload()).name).isEqualTo("keep");
    }

    private static DomainEventData<DomainEvent> wrap(DomainEvent event, String arId) {
        return new DomainEventData<>() {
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
}
