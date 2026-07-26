package com.orion.it.event;

import com.orion.api.annotation.Subscribe;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.core.event.integration.IntegrationEventConverter;
import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.core.outbox.OutboxEventEntity.EventType;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.eventbus.redis.config.properties.RedisStreamProperties;
import com.orion.example.ExampleApp;
import com.orion.example.domain.OrderId;
import com.orion.example.domain.OrderRepository;
import com.orion.example.domain.OrderStatus;
import com.orion.example.domain.event.OrderCreatedEvent;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.it.fixture.RedisContainerFixture;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P3-1a-3 全链路回归 IT：保存聚合 → outbox 持久化 → AFTER_COMMIT → claim → domain bus publish →
 * markSucceed，端到端验证类型合并后事件发布链路语义不变。
 *
 * <p><b>验收链路</b>（[09-P3-1a-3 验收②](../doc/project-refactor-plan/09-execution-plan-p3-1a.md)）：
 * <ol>
 *   <li>MockMvc 打 {@code OrderController} → {@code OrderCreateCmdHandler} → {@code Order.create()}
 *       → {@code raiseEvent(OrderCreatedEvent)}</li>
 *   <li>{@code DomainEventBatchProcessor.persistAndPublish}（事务内）→ outbox 保存 INIT 行 +
 *       发 {@code DomainEventTransactionCommittedEvent}</li>
 *   <li>事务提交 → {@code EventPublisherListener.handle(DomainEventTransactionCommittedEvent)}
 *       （AFTER_COMMIT 阶段，{@code @TransactionalEventListener}）</li>
 *   <li>{@code outboxEventService.claim(eventId, workerId)} → {@code eventBus.domain().publish} →
 *       {@code OrderCreatedEventHandler.handle} + {@link OrderCreatedHandlerProbe} 触发（领域事件本地投递）</li>
 *   <li>{@code outboxEventService.markSucceed(eventId, workerId)} → outbox 行状态 SUCCEED</li>
 * </ol>
 *
 * <p><b>P1 review followup</b>：加 test-only {@link OrderCreatedHandlerProbe}（具名
 * {@code DomainEventHandler<OrderCreatedEvent>} bean），记录收到的 orderId 并断言等于 MockMvc 创建的订单 ID——
 * 防止「handler 注册/扫描坏掉时 {@link com.orion.event.core.domain.EventHandlerInvoker#handle} 静默 return」
 * 导致 IT 假绿（仅 outbox SUCCEED 不证 handler 被调用）。
 *
 * <p><b>P2 review followup</b>：加 test-only {@link OrderCreatedIntegrationEventConverter}（deprecated converter
 * 兼容路径），覆盖「保留旧转换器路径但降级」的真实兼容链路——{@code OrderCreatedEvent} → 转换 →
 * {@link OrderCreatedIntegrationEvent} → integration outbox INIT → AFTER_COMMIT → claim →
 * {@code eventBus.integration().publish} → Redis stream 写入 → markSucceed。
 *
 * <p><b>断言</b>：
 * <ul>
 *   <li>① outbox DOMAIN 行存在且状态 {@link EventState#SUCCEED}（领域事件链路完成）</li>
 *   <li>② outbox DOMAIN 行的 {@code eventClass} 包含 {@code OrderCreatedEvent}（领域事件类型合并后仍正确传递）</li>
 *   <li>③ {@link OrderCreatedHandlerProbe} 收到的 orderId == MockMvc 创建的订单 ID（P1：handler 确实被调用）</li>
 *   <li>④ outbox INTEGRATION 行存在且状态 {@link EventState#SUCCEED}（P2：converter 兼容路径链路完成）</li>
 *   <li>⑤ outbox INTEGRATION 行的 {@code eventClass} 包含 {@link OrderCreatedIntegrationEvent}（P2：转换后类型正确）</li>
 *   <li>⑥ Redis stream key = {@code event:stream:order.created.integration} 至少一条 entry（P2：Redis 发布生效）</li>
 *   <li>⑦ Order 持久化状态 {@link OrderStatus#PENDING}（聚合保存成功）</li>
 * </ul>
 *
 * <p><b>集成事件 standalone Redis 发布</b>：本 IT 通过 test-only converter 覆盖了「聚合 → converter →
 * integration outbox → Redis stream」兼容路径。{@link PublishedTopicPublishIT}（P3-2a）覆盖 standalone
 * Redis 发布（无聚合、无 converter，直接 {@code eventBus.integration().publish}）。
 */
@SpringBootTest(classes = ExampleApp.class, webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Import(EventE2EPublishChainIT.E2EProbeConfig.class)
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration,"
                + "com.orion.redis.config.OrionRedisAutoConfig,"
                // 2.1-K5 双 broker 守卫：orion-integration-test classpath 含 orion-event-bus-kafka（供 Kafka 单测 / 选择性 import IT），
                // 本 Redis 全栈 IT 排除 Kafka auto-config，避免 KafkaBrokerExclusivityGuard 误 fire（Redis 路径不激活 Kafka）。
                + "com.orion.eventbus.kafka.config.OrionEventBusKafkaAutoConfig,"
                + "com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig,"
                + "com.orion.eventbus.kafka.config.KafkaTopicAdminAutoConfig,"
                // #16a：该 ExampleApp IT 不声明 projection-jpa；仅隔离 integration-test 聚合 classpath 的候选。
                + "com.orion.projection.jpa.config.OrionProjectionJpaAutoConfig,"
                + "com.orion.starter.jpa.OrionProjectionAutoConfig"
})
class EventE2EPublishChainIT {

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

    /**
     * test-only 装配：P1 handler probe + P2 deprecated converter。
     *
     * <p>两个 bean 都是 test-only，不进入生产代码。probe 是具名 {@link DomainEventHandler}，被
     * {@code EventHandlerRegistrar} 自动注册进 {@code EventHandlerInvoker}；converter 被
     * {@code IntegrationEventConversionManager} 自动注册，使 {@code conversionManager.isSupported(OrderCreatedEvent)}
     * 返回 true，触发 {@code DomainEventBatchProcessor} 的 integration 分支。
     */
    @TestConfiguration
    static class E2EProbeConfig {

        /** P1：handler probe——记录收到的 orderId，证明 handler 链确实被调用 */
        @Bean
        OrderCreatedHandlerProbe orderCreatedHandlerProbe() {
            return new OrderCreatedHandlerProbe();
        }

        /** P2：deprecated converter 兼容路径——OrderCreatedEvent → OrderCreatedIntegrationEvent */
        @Bean
        @SuppressWarnings("deprecation") // P3-1a-3：IntegrationEventConverter 已 @Deprecated，本 test-only bean 刻意覆盖兼容路径
        OrderCreatedIntegrationEventConverter orderCreatedIntegrationEventConverter() {
            return new OrderCreatedIntegrationEventConverter();
        }
    }

    /**
     * P1 probe：具名 {@link DomainEventHandler}，记录收到的 orderId。
     *
     * <p>与生产 {@code OrderCreatedEventHandler} 共存（{@code EventHandlerRegistrar} 注入
     * {@code List<DomainEventHandler<?>>} 全量注册）——两者均会被 {@code EventHandlerInvoker.handle} 调用。
     */
    static class OrderCreatedHandlerProbe implements DomainEventHandler<OrderCreatedEvent> {
        private final AtomicReference<String> receivedOrderId = new AtomicReference<>();

        @Override
        public void handle(OrderCreatedEvent event) {
            receivedOrderId.set(event.getOrderId());
        }

        String receivedOrderId() {
            return receivedOrderId.get();
        }

        void reset() {
            receivedOrderId.set(null);
        }
    }

    /**
     * P2 test-only 集成事件：{@code @Subscribe("order.created.integration")} 显式 topic，
     * 无 {@code @Published}（走 legacy 路径，不触发 {@code PublishedEventContractValidator}）。
     *
     * <p>继承 {@link IntegrationEvent}（core 抽象基类，sibling 维持），构造期 {@code generateTopic()}
     * 解析 {@code @Subscribe} 得 {@code "order.created.integration"} 作为 {@code getTopic()} 返回值。
     */
    @Subscribe("order.created.integration")
    static class OrderCreatedIntegrationEvent extends IntegrationEvent {
        public OrderCreatedIntegrationEvent() {
            super();
        }
    }

    /**
     * P2 test-only converter：{@link OrderCreatedEvent} → {@link OrderCreatedIntegrationEvent}。
     *
     * <p>命名类（非 lambda）——{@code IntegrationEventConversionManager.registerConverter} 通过
     * {@code ClassKit.resolveGenericTypeClass} 解析泛型参数，需要具名类的 {@code getGenericInterfaces()} 类型信息。
     */
    @SuppressWarnings("deprecation") // P3-1a-3：IntegrationEventConverter 已 @Deprecated，本 test-only converter 刻意覆盖兼容路径
    static class OrderCreatedIntegrationEventConverter
            implements IntegrationEventConverter<OrderCreatedEvent, OrderCreatedIntegrationEvent> {
        @Override
        public OrderCreatedIntegrationEvent convert(OrderCreatedEvent domainEvent) {
            return new OrderCreatedIntegrationEvent();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private OrderCreatedHandlerProbe handlerProbe;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private RedisStreamProperties redisStreamProperties;

    @AfterEach
    void cleanupRedisStream() {
        // 避免跨测试方法 Redis stream 残留导致断言假绿
        String streamKey = redisStreamProperties.buildStreamKey("order.created.integration");
        redisTemplate.delete(streamKey);
        handlerProbe.reset();
    }

    @Test
    void createOrder_fullEventChain_outboxSucceedAndDomainEventDelivered() throws Exception {
        // ① 保存聚合：MockMvc → OrderController → OrderCreateCmdHandler → Order.create() → raiseEvent(OrderCreatedEvent)
        String orderId = mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"c-e2e","customerName":"Bob","totalAmount":50.00,"remark":"p3-1a-3 e2e"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(orderId).as("创建订单应返回非空 orderId").isNotBlank();

        // ② Order 持久化状态验证（聚合保存成功）
        com.orion.example.domain.Order persisted = orderRepository.findById(new OrderId(orderId)).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(OrderStatus.PENDING);

        // ③ outbox DOMAIN 行存在且状态推进到 SUCCEED（AFTER_COMMIT + claim + domain bus publish + markSucceed 全链路完成）
        //    publish 失败会 markFailed → 状态不会是 SUCCEED；用 awaitility 等 AFTER_COMMIT 异步推进
        await()
                .atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> {
                    List<OutboxEvent> domainSucceedRows = outboxEventRepository.findAll().stream()
                            .filter(r -> r.getEventKind() == EventType.DOMAIN)
                            .filter(r -> r.getState() == EventState.SUCCEED)
                            .toList();
                    assertThat(domainSucceedRows)
                            .as("outbox 应至少有一行 DOMAIN SUCCEED（OrderCreatedEvent 持久化 + 全链路完成）")
                            .isNotEmpty();
                    boolean hasOrderCreatedEventClass = domainSucceedRows.stream()
                            .anyMatch(r -> r.getEventClass() != null && r.getEventClass().contains("OrderCreatedEvent"));
                    assertThat(hasOrderCreatedEventClass)
                            .as("outbox DOMAIN SUCCEED 行的 eventClass 应包含 OrderCreatedEvent（领域事件类型合并后仍正确传递）")
                            .isTrue();
                });

        // ④ P1 review followup：handler probe 断言——证明 handler 链确实被调用（防止 EventHandlerInvoker 静默 return 假绿）
        await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(handlerProbe.receivedOrderId())
                        .as("OrderCreatedHandlerProbe 应收到 OrderCreatedEvent（handler 注册/扫描正常），orderId == MockMvc 创建的订单 ID")
                        .isEqualTo(orderId));
    }

    /**
     * P2 review followup：deprecated converter 兼容路径——OrderCreatedEvent → 转换 → integration outbox →
     * AFTER_COMMIT → Redis stream 写入 → markSucceed。
     *
     * <p>覆盖「保留旧转换器路径但降级」的真实兼容链路（{@link IntegrationEventConverter} 已 {@code @Deprecated}
     * 但装配保留兼容期一个大版本）。
     */
    @Test
    void createOrder_withDeprecatedConverter_integrationOutboxSucceedAndRedisStreamWritten() throws Exception {
        String orderId = mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"c-conv","customerName":"Carol","totalAmount":75.00,"remark":"p3-1a-3 converter"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(orderId).as("创建订单应返回非空 orderId").isNotBlank();

        // ⑤ outbox INTEGRATION 行存在且状态推进到 SUCCEED（converter 触发 + AFTER_COMMIT + claim + redis bus publish + markSucceed）
        String integrationStreamKey = redisStreamProperties.buildStreamKey("order.created.integration");
        await()
                .atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> {
                    List<OutboxEvent> integrationSucceedRows = outboxEventRepository.findAll().stream()
                            .filter(r -> r.getEventKind() == EventType.INTEGRATION)
                            .filter(r -> r.getState() == EventState.SUCCEED)
                            .toList();
                    assertThat(integrationSucceedRows)
                            .as("outbox 应至少有一行 INTEGRATION SUCCEED（converter 兼容路径触发 + 全链路完成）")
                            .isNotEmpty();
                    boolean hasConverterEventClass = integrationSucceedRows.stream()
                            .anyMatch(r -> r.getEventClass() != null
                                    && r.getEventClass().contains("OrderCreatedIntegrationEvent"));
                    assertThat(hasConverterEventClass)
                            .as("outbox INTEGRATION SUCCEED 行的 eventClass 应包含 OrderCreatedIntegrationEvent（转换后类型正确）")
                            .isTrue();
                });

        // ⑥ Redis stream key 至少一条 entry（Redis 发布生效——eventBus.integration().publish 写 stream）
        assertThat(redisTemplate.opsForStream().size(integrationStreamKey))
                .as("Redis stream [%s] 应至少一条 entry（converter → integration outbox → Redis 发布链路完成）",
                        integrationStreamKey)
                .isGreaterThan(0);
    }
}
