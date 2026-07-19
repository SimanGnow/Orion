package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventData;
import com.orion.core.event.annotation.ProjectionProcess;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.example.domain.event.OrderCreatedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * P3-1a-2 N1 收口回归 + 站点 #6 handler 链 fail-fast 负向用例。
 *
 * <p>裁决基线：[ADR-0004 §2.4 #1 + §2.6](../doc/project-refactor-plan/adr/0004-event-type-hierarchy-merge.md) /
 * [09-P3-1a §8 #9](../doc/project-refactor-plan/09-execution-plan-p3-1a.md)。
 *
 * <p>N1 收口（站点 #1）：{@code DomainProjectionRegistrar} 加 {@code IntegrationEvent.class.isAssignableFrom(paramType)}
 * 优先排除——{@code @ProjectionProcess} bean 的 {@code on(IntegrationEvent子类型)} 方法不被注册为领域投影。
 * 本测试构造合成 {@code @ProjectionProcess} bean，含 {@code on(OrderCreatedEvent)} + {@code on(PublishedDistributedEvent)}
 * 两个方法，验证：
 * <ul>
 *   <li>① {@code afterSingletonsInstantiated()} 不抛（排除生效，未触发 #6 fail-fast）</li>
 *   <li>② {@code on(OrderCreatedEvent)} 被注册——发 {@code DomainEventData<OrderCreatedEvent>} 触发计数</li>
 *   <li>③ {@code on(PublishedDistributedEvent)} 不被注册——发 {@code DomainEventData<PublishedDistributedEvent>} 不触发</li>
 * </ul>
 *
 * <p>站点 #6 fail-fast（{@link EventHandlerInvoker#registerHandler}）：resolved 事件类型 IS-A
 * {@link com.orion.api.event.IntegrationEvent} 即抛 {@link IllegalStateException}。覆盖两条注册路径：
 * <ul>
 *   <li>④ {@code registerHandler(Class<?>, ...)} 显式 eventType 路径</li>
 *   <li>⑤ {@code registerHandler(DomainEventHandler<?>)} resolver 路径（解析泛型后命中汇聚点）</li>
 *   <li>⑥ 正向基线：{@code registerHandler(DomainEvent子类型, ...)} 正常注册（不抛）</li>
 * </ul>
 */
@DisplayName("P3-1a-2 N1 收口回归 + 站点 #6 handler 链 fail-fast")
class DomainProjectionRegistrarMergeRegressionTest {

    // ── N1 收口回归（站点 #1）──────────────────────────────────

    @Test
    @DisplayName("N1-① afterSingletonsInstantiated() 不抛（IntegrationEvent 排除生效，未触发 #6 fail-fast）")
    void n1_excludesIntegrationEvent_noFailFast() {
        TestProjection projection = new TestProjection();
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        DomainProjectionRegistrarHarness harness = new DomainProjectionRegistrarHarness(invoker, projection);

        // 不抛即证：DomainProjectionRegistrar 排除 on(PublishedDistributedEvent)，未触发 EventHandlerInvoker fail-fast
        assertThatCode(harness::instantiate)
                .as("排除 on(IntegrationEvent子类型) 后不触发 #6 fail-fast")
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("N1-② on(OrderCreatedEvent) 被注册——发 DomainEventData<OrderCreatedEvent> 触发计数")
    void n1_domainEventOnMethodRegisteredAndInvoked() {
        TestProjection projection = new TestProjection();
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        new DomainProjectionRegistrarHarness(invoker, projection).instantiate();

        invoker.handle(domainEventDataOf(new OrderCreatedEvent("o-1", "c-1", BigDecimal.TEN)));

        assertThat(projection.domainInvokeCount.get())
                .as("on(OrderCreatedEvent) 被注册并触发")
                .isEqualTo(1);
    }

    @Test
    @DisplayName("N1-③ on(PublishedDistributedEvent) 不被注册——发 DomainEventData<PublishedDistributedEvent> 不触发")
    void n1_integrationEventOnMethodNotRegistered() {
        TestProjection projection = new TestProjection();
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        new DomainProjectionRegistrarHarness(invoker, projection).instantiate();

        // 合并后 PublishedDistributedEvent IS-A DomainEvent，DomainEventData<PublishedDistributedEvent> 合法泛型
        invoker.handle(domainEventDataOf(new PublishedDistributedEvent()));

        assertThat(projection.integrationInvokeCount.get())
                .as("on(PublishedDistributedEvent) 不被注册（N1 排除生效），发集成事件不触发")
                .isZero();
    }

    // ── 站点 #6 handler 链 fail-fast（EventHandlerInvoker）──────

    @Test
    @DisplayName("#6-④ registerHandler(IntegrationEvent子类型, handler) → IllegalStateException")
    void site6_explicitEventTypeArg_throwsFailFast() {
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        DomainEventHandler<DomainEvent> dummyHandler = event -> { /* no-op */ };

        assertThatThrownBy(() -> invoker.registerHandler(PublishedDistributedEvent.class, dummyHandler))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DomainEventHandler<集成事件子类型>")
                .hasMessageContaining("P3-3 单总线前禁止")
                .hasMessageContaining("ADR-0004 §2.6");
    }

    @Test
    @DisplayName("#6-⑤ registerHandler(DomainEventHandler<IntegrationEvent子类型>) → resolver 路径抛 IllegalStateException")
    void site6_resolverPath_throwsFailFast() {
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        DomainEventHandler<PublishedDistributedEvent> handler = new DomainEventHandler<>() {
            @Override
            public void handle(PublishedDistributedEvent domainEvent) {
                // no-op
            }
        };

        assertThatThrownBy(() -> invoker.registerHandler(handler))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DomainEventHandler<集成事件子类型>");
    }

    @Test
    @DisplayName("#6-⑥ 正向基线：registerHandler(DomainEvent子类型, handler) 正常注册（不抛）")
    void site6_domainEventTypeArg_registeredNormally() {
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        DomainEventHandler<OrderCreatedEvent> handler = new DomainEventHandler<>() {
            @Override
            public void handle(OrderCreatedEvent domainEvent) {
                // no-op
            }
        };

        assertThatCode(() -> invoker.registerHandler(OrderCreatedEvent.class, handler))
                .as("DomainEvent 子类型 handler 正常注册（不触发 fail-fast）")
                .doesNotThrowAnyException();
    }

    // ── 合成 fixture ──────────────────────────────────────────

    /**
     * 合成 {@code @ProjectionProcess} bean：含 {@code on(OrderCreatedEvent)}（领域事件）+
     * {@code on(PublishedDistributedEvent)}（集成事件）两个方法。
     *
     * <p>N1 收口验证：合并后若 {@code DomainProjectionRegistrar} 不排除集成事件，
     * {@code on(PublishedDistributedEvent)} 会被误注册 → 注册时触发 #6 fail-fast →
     * {@code afterSingletonsInstantiated()} 抛。本 fixture 配合 N1 测试验证排除生效。</p>
     */
    @ProjectionProcess
    static class TestProjection {
        final AtomicInteger domainInvokeCount = new AtomicInteger();
        final AtomicInteger integrationInvokeCount = new AtomicInteger();

        public void on(OrderCreatedEvent event) {
            domainInvokeCount.incrementAndGet();
        }

        public void on(PublishedDistributedEvent event) {
            integrationInvokeCount.incrementAndGet();
        }
    }

    /** 构造 {@link DomainProjectionRegistrar} + {@link StaticApplicationContext} 的测试 harness。 */
    private static class DomainProjectionRegistrarHarness {
        private final com.orion.spring.event.domain.DomainProjectionRegistrar registrar;

        DomainProjectionRegistrarHarness(EventHandlerInvoker invoker, Object projectionBean) {
            StaticApplicationContext ctx = new StaticApplicationContext();
            ctx.getBeanFactory().registerSingleton("testProjection", projectionBean);
            ctx.refresh();
            // C2: DomainProjectionRegistrar 构造器增 InTransactionProjectionDispatcher（同事务派发器）
            registrar = new com.orion.spring.event.domain.DomainProjectionRegistrar(
                    invoker, new com.orion.spring.event.projection.InTransactionProjectionDispatcher());
            registrar.setApplicationContext(ctx);
        }

        void instantiate() {
            registrar.afterSingletonsInstantiated();
        }
    }

    /** 构造 {@link DomainEventData} 包装（合并后 {@code T extends DomainEvent} 接纳集成事件子类型）。 */
    private static <T extends DomainEvent> DomainEventData<T> domainEventDataOf(T payload) {
        return new DomainEventData<>() {
            @Override
            public String getEventId() {
                return "evt-1";
            }

            @Override
            public T getPayload() {
                return payload;
            }

            @Override
            public Instant getTimestamp() {
                return Instant.now();
            }

            @Override
            public String getArId() {
                return payload instanceof com.orion.api.event.IntegrationEvent ? null : "ar-1";
            }
        };
    }
}
