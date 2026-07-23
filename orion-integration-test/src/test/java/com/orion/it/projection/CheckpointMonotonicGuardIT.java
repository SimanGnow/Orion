package com.orion.it.projection;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.event.core.integration.BrokerPosition;
import com.orion.event.core.integration.PositionedIntegrationEventData;
import com.orion.event.core.integration.SimpleBrokerPosition;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.projection.ProjectionCheckpoint;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.projection.jpa.JpaProjectionCheckpointStore;
import com.orion.projection.jpa.ProjectionCheckpointEntity;
import jakarta.persistence.EntityManager;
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
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * C3a 红测②：JpaProjectionCheckpointStore 单调推进守卫 + checkpoint 续传（Testcontainers MySQL）。
 *
 * <p>验收 ③ 位点单调推进守卫（回退写拒绝）；验收 ② checkpoint 按 (projection_name, shard) 记录进度。</p>
 */
@SpringBootTest(classes = CheckpointMonotonicGuardIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class CheckpointMonotonicGuardIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Autowired
    JpaProjectionCheckpointStore store;

    @Autowired
    CheckpointEntityRepository repo;

    @Test
    @DisplayName("Kafka offset 单调推进：新位点 > 旧 -> 接受；回退 -> 拒绝")
    @Transactional
    void kafkaOffsetMonotonicAdvance() {
        String shard = "kafka:order-events:0";
        // 首次 checkpoint（新建）
        store.checkpoint(projCheckpoint("TestProj", shard, "100"));
        assertThat(repo.count()).isEqualTo(1);
        assertThat(repo.findAll().get(0).getLastProcessedPosition()).isEqualTo("100");

        // 推进到 101 -> 接受
        store.checkpoint(projCheckpoint("TestProj", shard, "101"));
        assertThat(repo.findAll().get(0).getLastProcessedPosition()).isEqualTo("101");

        // 回退到 100 -> 拒绝（IllegalStateException）
        assertThatThrownBy(() -> store.checkpoint(projCheckpoint("TestProj", shard, "100")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("回退");

        // 回退到 101（等于已记录）-> 拒绝（非严格递增）
        assertThatThrownBy(() -> store.checkpoint(projCheckpoint("TestProj", shard, "101")))
                .isInstanceOf(IllegalStateException.class);

        // 确认回退写未生效
        assertThat(repo.findAll().get(0).getLastProcessedPosition()).isEqualTo("101");
    }

    @Test
    @DisplayName("Redis RecordId 单调推进：新位点 > 旧 -> 接受；回退 -> 拒绝")
    @Transactional
    void redisRecordIdMonotonicAdvance() {
        String shard = "redis:order-stream";
        store.checkpoint(projCheckpoint("RedisProj", shard, "1700000000000-0"));
        store.checkpoint(projCheckpoint("RedisProj", shard, "1700000000000-1"));
        store.checkpoint(projCheckpoint("RedisProj", shard, "1700000000001-0"));

        // 回退 -> 拒绝
        assertThatThrownBy(() -> store.checkpoint(projCheckpoint("RedisProj", shard, "1700000000000-1")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("回退");

        assertThat(repo.findAll().stream()
                .filter(e -> e.getProjectionName().equals("RedisProj"))
                .findFirst()
                .get()
                .getLastProcessedPosition())
                .isEqualTo("1700000000001-0");
    }

    @Test
    @DisplayName("不同 shard 独立续传（多 partition 各自推进）")
    @Transactional
    void multipleShardsIndependent() {
        store.checkpoint(projCheckpoint("MultiProj", "kafka:topic:0", "10"));
        store.checkpoint(projCheckpoint("MultiProj", "kafka:topic:1", "20"));
        store.checkpoint(projCheckpoint("MultiProj", "kafka:topic:0", "11"));
        store.checkpoint(projCheckpoint("MultiProj", "kafka:topic:1", "21"));

        assertThat(repo.count()).isEqualTo(2);
        assertThat(repo.findByProjectionNameAndShard("MultiProj", "kafka:topic:0")
                .getLastProcessedPosition()).isEqualTo("11");
        assertThat(repo.findByProjectionNameAndShard("MultiProj", "kafka:topic:1")
                .getLastProcessedPosition()).isEqualTo("21");
    }

    private ProjectionCheckpoint projCheckpoint(String name, String shard, String position) {
        return new ProjectionCheckpoint() {
            @Override public String getProjectionName() { return name; }
            @Override public String getShard() { return shard; }
            @Override public String getLastProcessedPosition() { return position; }
        };
    }

    @SpringBootConfiguration
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackages = {"com.orion.projection.jpa", "com.orion.it.projection"})
    @EnableJpaRepositories(basePackages = {"com.orion.projection.jpa", "com.orion.it.projection"})
    static class TestApplication {
        @Bean
        JpaProjectionCheckpointStore jpaProjectionCheckpointStore(EntityManager em) {
            return new JpaProjectionCheckpointStore(em);
        }
    }
}
