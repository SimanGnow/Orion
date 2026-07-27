package com.orion.it.event;

import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventData;
import com.orion.event.bus.DomainEventBus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SR-3a 红线契约：保留的 core 事件基类与数据包装类型仍须兼容新 API/端口。
 *
 * <p>这些类型不是本任务的删除对象；本测试从 shim 专属测试中独立出来，防止退役测试时
 * 一并丢失对红线边界的覆盖。</p>
 */
@DisplayName("SR-3a 红线事件契约")
class EventRedlineContractTest {

    @Test
    @DisplayName("保留的数据包装类型仍兼容 api 类型与原有数据层级")
    void retainedDataWrappersPreserveApiAndLegacyHierarchy() {
        assertThat(com.orion.api.event.data.EventData.class)
                .isAssignableFrom(com.orion.core.event.data.EventData.class);
        assertThat(com.orion.api.event.data.DomainEventData.class)
                .isAssignableFrom(com.orion.core.event.data.DomainEventData.class);
        assertThat(com.orion.api.event.data.IntegrationEventData.class)
                .isAssignableFrom(com.orion.core.event.data.IntegrationEventData.class);

        assertThat(com.orion.core.event.data.EventData.class)
                .isAssignableFrom(com.orion.core.event.data.DomainEventData.class);
        assertThat(com.orion.core.event.data.EventData.class)
                .isAssignableFrom(com.orion.core.event.data.IntegrationEventData.class);
    }

    @Test
    @DisplayName("保留的 core 事件基类仍是 api 事件")
    void retainedCoreBaseEventsStillImplementApiContracts() {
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
    @DisplayName("保留的 core 数据包装实例仍可传入新总线端口")
    void retainedCoreDataInstanceFlowsThroughNewBusPort() {
        com.orion.core.event.data.DomainEventData<com.orion.core.event.DomainEvent> coreData =
                new com.orion.core.event.data.DomainEventData<>() {
                    @Override
                    public String getEventId() {
                        return "evt-1";
                    }

                    @Override
                    public com.orion.core.event.DomainEvent getPayload() {
                        return null;
                    }

                    @Override
                    public Instant getTimestamp() {
                        return Instant.EPOCH;
                    }

                    @Override
                    public String getArId() {
                        return "ar-1";
                    }
                };

        assertThat(coreData).isInstanceOf(com.orion.core.event.data.EventData.class);

        AtomicReference<DomainEventData<?>> captured = new AtomicReference<>();
        DomainEventBus bus = (mode, events) -> captured.set(events);

        bus.publish(EventProcessingMode.SYNC, coreData);

        assertThat(captured.get()).isSameAs(coreData);
    }
}
