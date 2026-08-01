package com.orion.eventbus.redis.codec;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.api.event.IntegrationEvent;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * 接收端 {@link IntegrationEventData} 的具体实现（P2-8 迁入 event-bus-redis 的消费侧解码容器）。
 * <p>
 * 用于 listener / pending recovery 接收路径的 JSON 反序列化目标：Gson 无法直接反序列化到
 * {@link IntegrationEventData} 接口（{@code Interfaces can't be instantiated}），故用本具体类作接收侧「容器」，
 * 保留 eventId / topic / timestamp + typed payload（由 {@link IntegrationEventDeserializer} 经
 * {@code IntegrationEventTypeResolver} 解析填充），让 invoker 通过 payload.getClass() 派发到注册的 handler。
 * <p>
 * P2-8：实现 {@code com.orion.api.event.data.IntegrationEventData}（消费方 listener/recovery 本就以该 api 类型
 * 持有）；U4 将 payload 收窄到 API 契约，adapter 不再依赖实现基类。
 */
@Getter
@Setter
@NoArgsConstructor
public class ReceivedIntegrationEventData implements IntegrationEventData<IntegrationEvent> {

    private String eventId;
    private Instant timestamp;
    private String topic;
    private IntegrationEvent payload;

    @Override
    public Class<IntegrationEvent> getType() {
        return IntegrationEvent.class;
    }
}
