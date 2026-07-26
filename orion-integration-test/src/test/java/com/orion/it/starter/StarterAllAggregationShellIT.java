package com.orion.it.starter;

import com.orion.core.event.bus.IntegrationEventBus;
import com.orion.event.bus.EventBus;
import com.orion.eventbus.redis.RedisEventBus;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import com.orion.example.ExampleApp;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.it.fixture.RedisContainerFixture;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * GA-4 验收 ②(b)：starter-all 聚合壳启动——「仅切 artifactId 不改业务码」兼容路径。
 *
 * <p>P1-7 拆分 starter 后，旧 artifactId {@code orion-spring-boot-starter} 保留为聚合壳
 * （starter-core + starter-jpa + starter-redis），与 1.x 全家桶等价。本 IT 验证：
 * 1.x 业务方仅将 {@code <artifactId>orion-spring-boot-starter</artifactId>} 的 version 从 1.x
 * 升到 2.0-GA，<b>不改任何业务码 / 配置</b>，应用即可正常启动且三个 starter 的关键 bean 全部就位。
 *
 * <p><b>验收链路</b>（[09-GA §GA-4 ②(b)]、[acceptance/p1-7-split-starter.md]）：
 * <ul>
 *   <li>ExampleApp（1.x 风格业务入口）+ MySQL + Redis Testcontainers 全栈启动</li>
 *   <li>不排除 {@code OrionRedisAutoConfig}——验证聚合壳完整 Redis 栈（含 Redisson + Stream）装配</li>
 *   <li>排除 Mongo（ExampleApp 不用 Mongo）</li>
 *   <li>starter-core 的 {@link EventBus} bean 存在</li>
 *   <li>starter-jpa 的 {@link OutboxEventRepository} bean 存在</li>
 *   <li>starter-redis 的 {@link IntegrationEventBus} bean 是 {@link RedisEventBus}（非 NoOp 兜底）</li>
 *   <li>starter-redis 的 {@link RedisStreamProperties} bean 存在</li>
 * </ul>
 *
 * <p><b>1.x → 2.0-GA 兼容路径</b>：本 IT 是「仅切 artifactId」路径的端到端验证——
 * 若聚合壳装配断裂（autoconfig ordering / bean 冲突 / 缺依赖），本 IT 将在启动期 fail-fast，
 * 防止 2.0-GA 发布后 1.x 用户升级即炸。
 */
@SuppressWarnings("deprecation") // GA-4 ②(b)：com.orion.core.event.bus.IntegrationEventBus 已 @Deprecated（P1-4 迁移到 com.orion.event.bus），此处刻意验证旧 IntegrationEventBus 类型注入仍可用（RedisEventBus 显式 implements 旧接口，1.x 兼容路径）。EventBus 则注入新类型 com.orion.event.bus.EventBus——SimpleEventBusManager（新）未 implements 旧 com.orion.core.event.bus.EventBus，旧 EventBus 注入路径不支持（见验收文档「设计偏差①」）。
@DisplayName("GA-4 ②(b) starter-all 聚合壳启动——仅切 artifactId 业务码不改")
@SpringBootTest(classes = ExampleApp.class, webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration,"
                // 2.1-K5 双 broker 守卫：orion-integration-test classpath 含 orion-event-bus-kafka（供 Kafka 单测 / 选择性 import IT），
                // 本 starter-all（Redis 栈）聚合壳 IT 排除 Kafka auto-config，避免 KafkaBrokerExclusivityGuard 误 fire（聚合壳不含 Kafka）。
                + "com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig,"
                + "com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig,"
                + "com.orion.eventbus.kafka.config.KafkaTopicAdminAutoConfig,"
                // #16a：starter-all 兼容壳测试验证既有组合，不因 integration-test 聚合 classpath 隐式 opt-in 投影。
                + "com.orion.projection.jpa.config.OrionProjectionJpaAutoConfig,"
                + "com.orion.starter.jpa.OrionProjectionAutoConfig"
})
class StarterAllAggregationShellIT {

    @Container
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Container
    static final GenericContainer<?> REDIS = RedisContainerFixture.newContainer()
            .withCommand("redis-server", "--requirepass", "testpass");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(RedisContainerFixture.REDIS_PORT));
        registry.add("spring.data.redis.password", () -> "testpass");
    }

    @Autowired
    private EventBus eventBus;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private IntegrationEventBus integrationEventBus;

    @Autowired
    private RedisStreamProperties redisStreamProperties;

    @Test
    void contextLoads_withAggregationShell_allStartersActive() {
        // ① starter-core：EventBus bean 存在（领域事件总线 + 集成事件总线聚合入口）
        //    注：注入新类型 com.orion.event.bus.EventBus（SimpleEventBusManager 未 implements 旧 core.event.bus.EventBus）
        assertThat(eventBus)
                .as("starter-core 应装配 EventBus bean（聚合壳启动成功）")
                .isNotNull();

        // ② starter-jpa：OutboxEventRepository bean 存在（JPA outbox 持久化链路就位）
        assertThat(outboxEventRepository)
                .as("starter-jpa 应装配 OutboxEventRepository bean（JPA outbox 链路就位）")
                .isNotNull();

        // ③ starter-redis：IntegrationEventBus bean 是 RedisEventBus（非 NoOp 兜底）
        //    证明 @AutoConfigureBefore(name = "com.orion.starter.autoconfigure.OrionAutoConfig") ordering 生效：
        //    RedisEventBus（@ConditionalOnMissingBean）先于 EventBusConfig 的 NoOpIntegrationEventBus fallback 注册
        assertThat(integrationEventBus)
                .as("starter-redis 应装配 RedisEventBus（非 NoOpIntegrationEventBus 兜底）——@AutoConfigureBefore(ordering) 生效")
                .isInstanceOf(RedisEventBus.class);

        // ④ starter-redis：RedisStreamProperties bean 存在（Stream 发布 / 消费配置就位）
        assertThat(redisStreamProperties)
                .as("starter-redis 应装配 RedisStreamProperties bean（Stream 配置就位）")
                .isNotNull();
    }
}
