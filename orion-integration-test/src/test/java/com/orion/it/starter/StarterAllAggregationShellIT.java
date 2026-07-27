package com.orion.it.starter;

import com.orion.event.bus.EventBus;
import com.orion.event.bus.IntegrationEventBus;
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
 * GA-4 验收 ②(b)：starter-all 聚合模块启动与当前总线端口装配。
 *
 * <p>P1-7 拆分 starter 后，旧 artifactId {@code orion-spring-boot-starter} 保留为聚合壳
 * （starter-core + starter-jpa + starter-redis）。本 IT 验证当前聚合模块启动后，三个 starter 的关键 bean
 * 全部就位；SR-3a 后总线注入统一使用 {@code com.orion.event.bus} 端口。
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
 * <p><b>2.2 破坏性窗口</b>：旧 {@code core.event.bus} alias 已退役，不再验证旧类型注入；
 * 若聚合模块装配断裂（autoconfig ordering / bean 冲突 / 缺依赖），本 IT 将在启动期 fail-fast。
 */
@DisplayName("GA-4 ②(b) starter-all 聚合模块启动")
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
        //    注入当前 event.bus.EventBus 端口。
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
