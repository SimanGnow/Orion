package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.api.event.data.DomainEventData;
import com.orion.core.event.annotation.ProjectionProcess;
import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.domain.EventHandlerInvoker;
import com.orion.example.domain.event.OrderCreatedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.Order;
import org.springframework.context.support.StaticApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * P3 projection classification regression plus U4 unified payload handler registration.
 *
 * <p>裁决基线：[ADR-0004 §2.4 #1 + §2.6](../doc/project-refactor-plan/adr/0004-event-type-hierarchy-merge.md) /
 * [09-P3-1a §8 #9](../doc/project-refactor-plan/09-execution-plan-p3-1a.md)。
 *
 * <p>N1 收口（站点 #1）：{@code DomainProjectionRegistrar} 加 {@code IntegrationEvent.class.isAssignableFrom(paramType)}
 * 优先排除——{@code @ProjectionProcess} bean 的 {@code on(IntegrationEvent子类型)} 方法不被注册为领域投影。
 * 本测试构造合成 {@code @ProjectionProcess} bean，含 {@code on(OrderCreatedEvent)} + {@code on(PublishedDistributedEvent)}
 * 两个方法，验证：
 * <ul>
 *   <li>① {@code afterSingletonsInstantiated()} 不抛（投影分类排除生效）</li>
 *   <li>② {@code on(OrderCreatedEvent)} 被注册——发 {@code DomainEventData<OrderCreatedEvent>} 触发计数</li>
 *   <li>③ {@code on(PublishedDistributedEvent)} 不被注册——发 {@code DomainEventData<PublishedDistributedEvent>} 不触发</li>
 * </ul>
 *
 * <p>U4 removes the historical site #6 fail-fast from {@link EventHandlerInvoker#registerHandler}. The regression
 * covers both registration paths:
 * <ul>
 *   <li>④ {@code registerHandler(Class<?>, ...)} 显式 eventType 路径</li>
 *   <li>⑤ {@code registerHandler(DomainEventHandler<?>)} resolver 路径（解析泛型后命中汇聚点）</li>
 *   <li>⑥ 正向基线：{@code registerHandler(DomainEvent子类型, ...)} 正常注册（不抛）</li>
 * </ul>
 */
@DisplayName("P3 projection classification + U4 unified payload handlers")
class DomainProjectionRegistrarMergeRegressionTest {

    // ── N1 收口回归（站点 #1）──────────────────────────────────

    @Test
    @DisplayName("N1-① afterSingletonsInstantiated() 不抛（IntegrationEvent 投影分类排除生效）")
    void n1_excludesIntegrationEvent_noFailFast() {
        TestProjection projection = new TestProjection();
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        DomainProjectionRegistrarHarness harness = new DomainProjectionRegistrarHarness(invoker, projection);

        assertThatCode(harness::instantiate)
                .as("排除 on(IntegrationEvent子类型) 后投影注册完成")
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

    // ── U4 统一 payload handler 注册面 ────────────────────────

    @Test
    @DisplayName("#6-④ registerHandler(IntegrationEvent子类型, handler) → 注册成功")
    void site6_explicitEventTypeArg_registersSuccessfully() {
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        DomainEventHandler<DomainEvent> dummyHandler = event -> { /* no-op */ };

        assertThatCode(() -> invoker.registerHandler(PublishedDistributedEvent.class, dummyHandler))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("#6-⑤ registerHandler(DomainEventHandler<IntegrationEvent子类型>) → resolver 注册成功")
    void site6_resolverPath_registersSuccessfully() {
        EventHandlerInvoker invoker = new EventHandlerInvoker();
        DomainEventHandler<PublishedDistributedEvent> handler = new DomainEventHandler<>() {
            @Override
            public void handle(PublishedDistributedEvent domainEvent) {
                // no-op
            }
        };

        assertThatCode(() -> invoker.registerHandler(handler))
                .doesNotThrowAnyException();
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
                .as("DomainEvent 子类型 handler 正常注册")
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("U4 shared registry preserves @Order across unified payload handlers")
    void sharedRegistryPreservesHandlerOrder() {
        EventHandlerRegistry registry = new EventHandlerRegistry();
        List<String> trace = new ArrayList<>();
        registry.registerHandler(new LateHandler(trace));
        registry.registerHandler(new EarlyHandler(trace));

        registry.dispatch(new PublishedDistributedEvent());

        assertThat(trace).containsExactly("early", "late");
    }

    // ── 合成 fixture ──────────────────────────────────────────

    /**
     * 合成 {@code @ProjectionProcess} bean：含 {@code on(OrderCreatedEvent)}（领域事件）+
     * {@code on(PublishedDistributedEvent)}（集成事件）两个方法。
     *
     * <p>N1 收口验证：{@code DomainProjectionRegistrar} 仍按投影语义排除历史 IntegrationEvent 子类型，
     * 与 U4 允许业务 payload handler 统一注册是两条独立边界。</p>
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

    @Order(2)
    private static final class LateHandler implements DomainEventHandler<PublishedDistributedEvent> {
        private final List<String> trace;

        private LateHandler(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void handle(PublishedDistributedEvent domainEvent) {
            trace.add("late");
        }
    }

    @Order(1)
    private static final class EarlyHandler implements DomainEventHandler<PublishedDistributedEvent> {
        private final List<String> trace;

        private EarlyHandler(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void handle(PublishedDistributedEvent domainEvent) {
            trace.add("early");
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
