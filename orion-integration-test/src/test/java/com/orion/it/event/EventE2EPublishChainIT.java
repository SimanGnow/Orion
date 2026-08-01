package com.orion.it.event;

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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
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
 * 全链路回归 IT：保存聚合 → outbox 持久化 → AFTER_COMMIT → claim → snapshot channel publish →
 * exact-key markSucceed，验证 U2 之后的本地投递链路。
 *
 * <p><b>验收链路</b>（[09-P3-1a-3 验收②](../doc/project-refactor-plan/09-execution-plan-p3-1a.md)）：
 * <ol>
 *   <li>MockMvc 打 {@code OrderController} → {@code OrderCreateCmdHandler} → {@code Order.create()}
 *       → {@code raiseEvent(OrderCreatedEvent)}</li>
 *   <li>{@code DomainEventBatchProcessor}（事务内）→ durable publisher 保存 INIT delivery snapshots +
 *       发 key-only committed event</li>
 *   <li>事务提交 → {@code EventPublisherListener.handle(OutboxDeliveryTransactionCommittedEvent)}
 *       （AFTER_COMMIT 阶段，{@code @TransactionalEventListener}）</li>
 *   <li>{@code claim(OutboxDeliveryKey, workerId)} → reload persisted snapshot →
 *       {@code OutboxChannelPublisher.publish(snapshot)} → {@code OrderCreatedEventHandler.handle} +
 *       {@link OrderCreatedHandlerProbe} 触发（领域事件本地投递）</li>
 *   <li>{@code markSucceed(OutboxDeliveryKey, workerId)} → exact outbox delivery 状态 SUCCEED</li>
 * </ol>
 *
 * <p><b>P1 review followup</b>：加 test-only {@link OrderCreatedHandlerProbe}（具名
 * {@code DomainEventHandler<OrderCreatedEvent>} bean），记录收到的 orderId 并断言等于 MockMvc 创建的订单 ID——
 * 防止「handler 注册/扫描坏掉时 {@link com.orion.event.core.domain.EventHandlerInvoker#handle} 静默 return」
 * 导致 IT 假绿（仅 outbox SUCCEED 不证 handler 被调用）。
 *
 * <p><b>断言</b>：
 * <ul>
 *   <li>① outbox DOMAIN 行存在且状态 {@link EventState#SUCCEED}（领域事件链路完成）</li>
 *   <li>② outbox DOMAIN 行的 {@code eventClass} 包含 {@code OrderCreatedEvent}（领域事件类型合并后仍正确传递）</li>
 *   <li>③ {@link OrderCreatedHandlerProbe} 收到的 orderId == MockMvc 创建的订单 ID（P1：handler 确实被调用）</li>
 *   <li>④ Order 持久化状态 {@link OrderStatus#PENDING}（聚合保存成功）</li>
 * </ul>
 */
@SpringBootTest(classes = ExampleApp.class, webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Import(EventE2EPublishChainIT.E2EProbeConfig.class)
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration,"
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

    /** test-only 装配：具名领域 handler probe。 */
    @TestConfiguration
    static class E2EProbeConfig {

        /** P1：handler probe——记录收到的 orderId，证明 handler 链确实被调用 */
        @Bean
        OrderCreatedHandlerProbe orderCreatedHandlerProbe() {
            return new OrderCreatedHandlerProbe();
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

    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private OrderCreatedHandlerProbe handlerProbe;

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

}
