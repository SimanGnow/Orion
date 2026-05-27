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
 * 注意：
 * <ul>
 *   <li>{@code getPayload()} 始终返回 null —— 反序列化无法在不知道具体子类的情况下重建 {@link IntegrationEvent}；
 *       业务侧如需 typed payload，应在 consumer 内基于 topic / type 字段自行二次反序列化。</li>
 *   <li>{@code topic} 直接来自 JSON 顶层字段（消息发布时由 RedisEventBus 写入）。</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
public class ReceivedIntegrationEventData implements IntegrationEventData<IntegrationEvent> {

    private String eventId;
    private Instant timestamp;
    private String topic;

    @Override
    public IntegrationEvent getPayload() {
        return null;
    }

    @Override
    public Class<IntegrationEvent> getType() {
        return IntegrationEvent.class;
    }
}
