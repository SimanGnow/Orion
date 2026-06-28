package com.orion.it.event;

import com.orion.core.outbox.OutboxEventEntity.EventState;
import com.orion.example.ExampleApp;
import com.orion.example.domain.OrderId;
import com.orion.example.domain.OrderRepository;
import com.orion.example.domain.OrderStatus;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.it.fixture.RedisContainerFixture;
import com.orion.outbox.jpa.entity.OutboxEvent;
import com.orion.outbox.jpa.repository.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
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
 *       {@code OrderCreatedEventHandler.handle} 触发（领域事件本地投递）</li>
 *   <li>{@code outboxEventService.markSucceed(eventId, workerId)} → outbox 行状态 SUCCEED</li>
 * </ol>
 *
 * <p><b>断言</b>：
 * <ul>
 *   <li>outbox 行存在且状态 {@link EventState#SUCCEED}（证明 AFTER_COMMIT + claim + publish + markSucceed
 *       全链路完成；publish 失败会 markFailed）</li>
 *   <li>outbox 行的 {@code payloadType} = {@code OrderCreatedEvent}（证明领域事件类型在合并后仍正确传递）</li>
 *   <li>Order 持久化状态 {@link OrderStatus#PENDING}（证明聚合保存成功）</li>
 * </ul>
 *
 * <p><b>集成事件 Redis 发布</b>：本仓 0 {@code IntegrationEventConverter} 实现，
 * {@code EventProcessingResult.fromEvents} 的 integration 分支不会被触发——集成事件 standalone
 * Redis 发布链路由 {@link PublishedTopicPublishIT}（P3-2a）覆盖。本 IT 聚焦领域事件全链路。
 *
 * <p><b>与 {@link ExampleBootstrapIT} 的关系</b>：后者验证「跨模块 bootstrap 装配 + controller smoke」，
 * 不断言 outbox/AFTER_COMMIT/事件投递；本 IT 补全事件链路断言。
 */
@SpringBootTest(classes = ExampleApp.class, webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration,"
                + "com.orion.redis.config.OrionRedisAutoConfig"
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

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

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

        // ③ outbox 行存在且状态推进到 SUCCEED（AFTER_COMMIT + claim + domain bus publish + markSucceed 全链路完成）
        //    publish 失败会 markFailed → 状态不会是 SUCCEED；用 awaitility 等 AFTER_COMMIT 异步推进
        await()
                .atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> {
                    List<OutboxEvent> rows = outboxEventRepository.findAll();
                    assertThat(rows)
                            .as("outbox 应至少有一行（OrderCreatedEvent 持久化）")
                            .isNotEmpty();
                    // 至少一行状态为 SUCCEED（OrderCreatedEvent 的 outbox 行）
                    boolean hasSucceed = rows.stream()
                            .anyMatch(r -> r.getState() == EventState.SUCCEED);
                    assertThat(hasSucceed)
                            .as("outbox 应有 SUCCEED 行（证明 AFTER_COMMIT + claim + publish + markSucceed 链路完成）")
                            .isTrue();
                });

        // ④ outbox SUCCEED 行的 eventClass 包含 OrderCreatedEvent（领域事件类型在合并后仍正确传递）
        List<OutboxEvent> succeedRows = outboxEventRepository.findAll().stream()
                .filter(r -> r.getState() == EventState.SUCCEED)
                .toList();
        assertThat(succeedRows)
                .as("应至少有一行 SUCCEED 的 outbox 行")
                .isNotEmpty();
        boolean hasOrderCreatedEventClass = succeedRows.stream()
                .anyMatch(r -> r.getEventClass() != null && r.getEventClass().contains("OrderCreatedEvent"));
        assertThat(hasOrderCreatedEventClass)
                .as("outbox SUCCEED 行的 eventClass 应包含 OrderCreatedEvent（领域事件类型合并后仍正确传递）")
                .isTrue();
    }
}
