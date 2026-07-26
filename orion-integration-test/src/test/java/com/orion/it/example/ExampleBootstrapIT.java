package com.orion.it.example;

import com.orion.event.bus.IntegrationEventBus;
import com.orion.eventbus.redis.RedisEventBus;
import com.orion.example.ExampleApp;
import com.orion.example.domain.Order;
import com.orion.example.domain.OrderId;
import com.orion.example.domain.OrderRepository;
import com.orion.example.domain.OrderStatus;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.it.fixture.RedisContainerFixture;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.spring.event.projection.AsyncProjectionRegistrar;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P1-8：拆分后整链路冒烟——以真 MySQL + Redis 启动真实 {@link ExampleApp}（@SpringBootApplication），
 * 经 MockMvc 打 {@code OrderController}，验证 example-api → example-application → example-domain →
 * starter-jpa 持久化 跨四个 Maven 子模块重组后仍能装配并端到端工作。
 *
 * <p>本 IT 是 09-execution-plan.md §P1-8 验收项「bootstrap 成功启动 + OrderController smoke test」的守卫。
 * P1-8 review followup [P1]：
 * <ul>
 *   <li>不再用 {@code ddl-auto=create-drop} 覆盖——走真 {@code validate} 路径，使 schema.sql 漂移即 IT 红，
 *       与生产保持一致；schema.sql 由 {@code spring.sql.init.mode=always} 在 Hibernate validate 前初始化。</li>
 *   <li>显式排除 {@code OrionRedisAutoConfig}（orion-integration-test classpath 含 @Deprecated 聚合壳，
 *       仅供其它旧 IT），并断言 IntegrationEventBus 是新模块的 {@link RedisEventBus}、上下文不存在
 *       {@code com.orion.redis.*} bean，钉死「bootstrap 只靠 starter-redis + 新 redis 模块」。</li>
 * </ul>
 * 数据源 / Redis 由 {@code @DynamicPropertySource} 直接注入容器坐标（覆盖 yaml 的 ${ORION_*_PASSWORD} 占位）。
 */
@SpringBootTest(classes = ExampleApp.class, webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        // orion-integration-test 的 classpath 含：
        //   1) orion-query-mongo（供其它 IT），示例本身不用 Mongo
        //   2) orion-redis（P1-6 @Deprecated 聚合壳，供 RedisLockReleaseIT 等其它 IT）
        //   3) orion-projection-jpa（供 CQRS IT；真实 example-bootstrap 未声明此 optional 依赖）
        // 全量 @SpringBootApplication 装配时会拉它们入场——排除以保证本 IT 反映「真实 example 部署」边界。
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration,"
                + "com.orion.redis.config.OrionRedisAutoConfig,"
                // 2.1-K5 双 broker 守卫：orion-integration-test classpath 含 orion-event-bus-kafka（供 Kafka 单测 / 选择性 import IT），
                // 本 Redis 全栈 IT 排除 Kafka auto-config，避免 KafkaBrokerExclusivityGuard 误 fire（Redis 路径不激活 Kafka）。
                + "com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig,"
                + "com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig,"
                + "com.orion.eventbus.kafka.config.KafkaTopicAdminAutoConfig,"
                // #16a：隔离 aggregate-test classpath 的投影自动装配；不改变真实 example 的 opt-in 语义。
                + "com.orion.projection.jpa.config.OrionProjectionJpaAutoConfig,"
                + "com.orion.starter.jpa.OrionProjectionAutoConfig"
})
class ExampleBootstrapIT {

    @Container
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    /**
     * redis:7.2-alpine 默认无认证；但示例 yaml 配置了 redis 密码，且 starter-redis 的 Redisson 启动即连接并发 AUTH。
     * 故让容器 {@code requirepass} 与下方注入的密码一致，模拟生产「带密码 Redis」，避免「AUTH without password configured」。
     */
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
    private MockMvc mockMvc;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private IntegrationEventBus integrationEventBus;

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void integrationEventBusIsNewRedisModule_noLegacyOrionRedisBeans() {
        // 钉死「bootstrap 使用 Redis」由新模块满足，而不是 NoOp / 旧聚合壳
        assertThat(integrationEventBus)
                .as("IntegrationEventBus 应由新 starter-redis 链路提供的 RedisEventBus 装配")
                .isInstanceOf(RedisEventBus.class);

        // 钉死「无旧 com.orion.redis.* 兼容壳参与关键 bean 装配」
        String[] beanNames = applicationContext.getBeanDefinitionNames();
        String[] legacyBeans = Arrays.stream(beanNames)
                .filter(name -> {
                    Class<?> type = applicationContext.getType(name);
                    return type != null && type.getName().startsWith("com.orion.redis.");
                })
                .toArray(String[]::new);
        assertThat(legacyBeans)
                .as("ExampleBootstrap 上下文不应包含 com.orion.redis.* 旧聚合壳 bean")
                .isEmpty();
    }

    @Test
    void projectionAutoConfigurationIsAbsent_fromAggregateTestClasspath() {
        assertThat(applicationContext.getBeansOfType(ProjectionCheckpointStore.class))
                .as("ExampleBootstrap 的聚合测试上下文不得因 test classpath 误装配投影 checkpoint store")
                .isEmpty();
        assertThat(applicationContext.getBeansOfType(AsyncProjectionRegistrar.class))
                .as("未显式 opt-in projection-jpa 的 ExampleBootstrap 不得装配异步投影 registrar")
                .isEmpty();
    }

    @Test
    void createThenPayOrder_acrossSplitModules() throws Exception {
        // 创建：api → mediator → OrderCreateCmdHandler → Order.create + repository.save（落库）
        String orderId = mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"c-1","customerName":"Alice","totalAmount":99.50,"remark":"p1-8 smoke"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(orderId).as("创建订单应返回非空 orderId").isNotBlank();

        // 支付：OrderPayCmdHandler 需 findById 重新加载 → 200 即证明订单已持久化且可检索
        mockMvc.perform(post("/api/orders/{orderId}/pay", orderId))
                .andExpect(status().isOk());

        // 直接断言持久化状态推进到 PAID
        Order persisted = orderRepository.findById(new OrderId(orderId)).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(OrderStatus.PAID);
    }
}
