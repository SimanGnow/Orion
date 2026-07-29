package com.orion.it.event;

import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.data.DomainEventData;
import com.orion.api.event.data.EventData;
import com.orion.api.event.data.IntegrationEventData;
import com.orion.event.bus.DomainEventBus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SR-4d 契约：core 事件基类仍兼容 API，事件数据包装只使用 API 层级。
 */
@DisplayName("SR-4d API 事件契约")
class EventRedlineContractTest {

    @Test
    @DisplayName("API 数据包装类型保持共同层级与兄弟关系")
    void apiDataWrappersPreserveHierarchy() {
        assertThat(EventData.class).isAssignableFrom(DomainEventData.class);
        assertThat(EventData.class).isAssignableFrom(IntegrationEventData.class);
        assertThat(DomainEventData.class.isAssignableFrom(IntegrationEventData.class)).isFalse();
        assertThat(IntegrationEventData.class.isAssignableFrom(DomainEventData.class)).isFalse();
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
    @DisplayName("API 数据包装实例仍可传入总线端口")
    void apiDataInstanceFlowsThroughBusPort() {
        DomainEventData<com.orion.core.event.DomainEvent> apiData = new DomainEventData<>() {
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

        assertThat(apiData).isInstanceOf(EventData.class);

        AtomicReference<DomainEventData<?>> captured = new AtomicReference<>();
        DomainEventBus bus = (mode, events) -> captured.set(events);

        bus.publish(EventProcessingMode.SYNC, apiData);

        assertThat(captured.get()).isSameAs(apiData);
    }
}
