package com.orion.core.event.integration;

import com.orion.core.event.data.IntegrationEventData;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * 接收端 {@link IntegrationEventData} 的具体实现。
 * <p>
 * 用于 listener / pending recovery 等接收路径的 JSON 反序列化目标：
 * Gson 无法直接反序列化到 {@link IntegrationEventData} 接口
 * （会抛 {@code JsonIOException: Interfaces can't be instantiated}），
 * 因此使用本具体类作为接收侧的「容器」，保留 eventId / topic / timestamp 等基本元数据。
 * <p>
 * P0-7 P1 修复（review followup）：增加 mutable {@code payload} 字段，
 * 配合 {@code IntegrationEventTypeResolver} 把 JSON payload 反序列化到具体 {@link IntegrationEvent}
 * 子类，让 {@code IntegrationEventHandlerInvoker} 通过 payload.getClass() 真正派发到注册的 handler；
 * 没有 typed payload 时 invoker 会跳过 handler 调用、listener 仍 XACK，导致消息静默丢失。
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
