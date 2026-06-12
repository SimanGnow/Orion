package com.orion.it.arch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.orion.event.core.domain.DomainEventHandler;
import com.orion.event.core.domain.EventHandlerInvoker;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P1-4 shim 兼容回归守卫。
 *
 * <p>P1-4 把 event 契约/数据接口上移 orion-api、总线端口抽到 orion-event-core，
 * orion-core 旧路径降级为 {@code @Deprecated} shim（{@code extends}/{@code implements} 新类型）。
 * enforcer 与 ArchUnit 只校验新模块的依赖边界，<b>无法</b>发现「旧 shim 与新类型断链」
 * 或「数据接口旧层级被切断」这类回归。本测试是唯一自动守卫，直到 P1-9 删除旧路径。</p>
 */
@DisplayName("P1-4 event 契约/数据/总线 shim 兼容守卫")
class EventTypeShimCompatTest {

    @Test
    @DisplayName("数据接口：core 旧类型同时 <: api 新类型 且 <: 旧 EventData 基类（dual-extends 未断裂）")
    void dataShimHierarchyPreserved() {
        // core <: api —— 旧实例可直接喂进引用 api 类型的新总线签名
        assertThat(com.orion.api.event.data.EventData.class)
                .isAssignableFrom(com.orion.core.event.data.EventData.class);
        assertThat(com.orion.api.event.data.DomainEventData.class)
                .isAssignableFrom(com.orion.core.event.data.DomainEventData.class);
        assertThat(com.orion.api.event.data.IntegrationEventData.class)
                .isAssignableFrom(com.orion.core.event.data.IntegrationEventData.class);

        // 旧层级保留 —— core.DomainEventData / IntegrationEventData 仍是 core.EventData
        // （EventProcessingStrategy / AbstractEventStore 等按 core.EventData 编程的代码不被切断）
        assertThat(com.orion.core.event.data.EventData.class)
                .isAssignableFrom(com.orion.core.event.data.DomainEventData.class);
        assertThat(com.orion.core.event.data.EventData.class)
                .isAssignableFrom(com.orion.core.event.data.IntegrationEventData.class);
    }

    @Test
    @DisplayName("事件契约：core 抽象类 <: api 接口（且仍 <: api.Event）")
    void eventContractShimHierarchyPreserved() {
        assertThat(com.orion.api.event.DomainEvent.class)
                .isAssignableFrom(com.orion.core.event.DomainEvent.class);
        assertThat(com.orion.api.event.IntegrationEvent.class)
                .isAssignableFrom(com.orion.core.event.integration.IntegrationEvent.class);
        assertThat(com.orion.api.event.Event.class)
                .isAssignableFrom(com.orion.core.event.DomainEvent.class);
        assertThat(com.orion.api.event.Event.class)
                .isAssignableFrom(com.orion.core.event.integration.IntegrationEvent.class);
    }

    @Test
    @DisplayName("总线端口：core.event.bus 旧 shim <: event-core 新端口")
    void busPortShimHierarchyPreserved() {
        assertThat(com.orion.event.bus.EventBus.class)
                .isAssignableFrom(com.orion.core.event.bus.EventBus.class);
        assertThat(com.orion.event.bus.DomainEventBus.class)
                .isAssignableFrom(com.orion.core.event.bus.DomainEventBus.class);
        assertThat(com.orion.event.bus.IntegrationEventBus.class)
                .isAssignableFrom(com.orion.core.event.bus.IntegrationEventBus.class);
    }

    @Test
    @DisplayName("旧 core.DomainEventData 实例可经 event-core 新总线端口签名发布，且仍是 core.EventData")
    void coreDataInstanceFlowsThroughNewBusPort() {
        com.orion.core.event.data.DomainEventData<com.orion.core.event.DomainEvent> coreData =
                new com.orion.core.event.data.DomainEventData<>() {
                    @Override public String getEventId() { return "evt-1"; }
                    @Override public com.orion.core.event.DomainEvent getPayload() { return null; }
                    @Override public Instant getTimestamp() { return Instant.EPOCH; }
                    @Override public String getArId() { return "ar-1"; }
                };

        // 旧实例仍是旧基类 EventData（dual-extends 未断裂）
        assertThat(coreData).isInstanceOf(com.orion.core.event.data.EventData.class);

        // event-core 新端口（lambda 实现），入参为 api.DomainEventData<?>
        AtomicReference<com.orion.api.event.data.DomainEventData<?>> captured = new AtomicReference<>();
        com.orion.event.bus.DomainEventBus bus = (mode, events) -> captured.set(events);

        // 旧实例直接喂进新签名（core <: api）
        bus.publish(com.orion.api.event.EventProcessingMode.SYNC, coreData);
        assertThat(captured.get()).isSameAs(coreData);
    }

    @Test
    @DisplayName("P2-3：纯 api.DomainEvent（不继承 core 抽象类）可经默认 EventHandlerInvoker 派发")
    void pureApiDomainEventSupportedByDefaultInvoker() {
        // 一个纯 api.event.DomainEvent 实现，不继承 orion-core 抽象类
        com.orion.api.event.DomainEvent pureApiEvent = new com.orion.api.event.DomainEvent() {
            @Override public String getId() { return "evt-x"; }
            @Override public Instant getRaisedAt() { return Instant.EPOCH; }
            @Override public String getArId() { return "ar-x"; }
            @Override public Long getVersion() { return 0L; }
        };
        com.orion.api.event.data.DomainEventData<com.orion.api.event.DomainEvent> data =
                new com.orion.api.event.data.DomainEventData<>() {
                    @Override public String getEventId() { return "evt-x"; }
                    @Override public com.orion.api.event.DomainEvent getPayload() { return pureApiEvent; }
                    @Override public Instant getTimestamp() { return Instant.EPOCH; }
                    @Override public String getArId() { return "ar-x"; }
                };

        EventHandlerInvoker invoker = new EventHandlerInvoker();
        AtomicReference<com.orion.api.event.DomainEvent> handled = new AtomicReference<>();
        DomainEventHandler<com.orion.api.event.DomainEvent> handler = handled::set;

        invoker.registerHandler(pureApiEvent.getClass(), handler);
        invoker.handle(data);

        assertThat(handled.get()).isSameAs(pureApiEvent);
    }

    @Test
    @DisplayName("EventHandlerInvoker：core 旧路径 shim <: event-core 新实现")
    void eventHandlerInvokerShimHierarchyPreserved() {
        assertThat(com.orion.event.core.domain.EventHandlerInvoker.class)
                .isAssignableFrom(com.orion.core.event.domain.EventHandlerInvoker.class);
    }
}
