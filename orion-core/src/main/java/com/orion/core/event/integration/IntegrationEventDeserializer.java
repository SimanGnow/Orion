package com.orion.core.event.integration;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.core.kit.GsonKit;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;

/**
 * 集成事件 JSON 反序列化工具。
 * <p>
 * P0-7 P1 修复（review followup）：listener / recovery scheduler 接收到 Redis Stream payload 后，
 * 通过本工具：
 * <ol>
 *   <li>解析 JSON 树拿到 {@code payload.topic}</li>
 *   <li>用 {@link IntegrationEventTypeResolver} 查 topic 对应的 typed {@link IntegrationEvent} 子类</li>
 *   <li>用 typed class 反序列化 payload，让 {@code IntegrationEventHandlerInvoker} 能通过
 *       payload.getClass() 派发到注册的 handler</li>
 * </ol>
 * 缺失 resolver 或未注册 topic 时，{@code data.payload} 留 null：listener 应在 ACK
 * 前记 ERROR 让调用方感知（避免静默丢弃业务事件）。
 */
@Slf4j
public final class IntegrationEventDeserializer {

    private IntegrationEventDeserializer() {
    }

    /**
     * 把 JSON envelope 反序列化为带 typed payload 的 {@link ReceivedIntegrationEventData}。
     *
     * @param json     Stream payload JSON 字符串（envelope 形态：{"eventId":..., "payload":{...}, "timestamp":...}）
     * @param resolver topic→class 解析器；null 时仅填元数据，payload 为 null
     * @return 包含 eventId/timestamp/topic（+typed payload，如能解析）的 ReceivedIntegrationEventData
     */
    public static ReceivedIntegrationEventData deserialize(String json,
                                                           com.orion.event.core.integration.IntegrationEventTypeResolver resolver) {
        ReceivedIntegrationEventData data = new ReceivedIntegrationEventData();
        if (json == null || json.isBlank()) {
            return data;
        }

        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) {
                log.warn("集成事件 envelope 不是 JsonObject，payload 与 typed handler 派发将跳过 json={}", json);
                return data;
            }
            root = parsed.getAsJsonObject();
        } catch (Throwable t) {
            log.warn("集成事件 envelope JSON 解析失败 json={}", json, t);
            return data;
        }

        if (root.has("eventId") && !root.get("eventId").isJsonNull()) {
            data.setEventId(root.get("eventId").getAsString());
        }
        if (root.has("timestamp") && !root.get("timestamp").isJsonNull()) {
            try {
                data.setTimestamp(Instant.parse(root.get("timestamp").getAsString()));
            } catch (Throwable ignored) {
                // 容错：timestamp 解析失败不阻塞业务派发
            }
        }

        JsonObject payloadObj = (root.has("payload") && root.get("payload").isJsonObject())
                ? root.getAsJsonObject("payload") : null;
        String topic = (payloadObj != null && payloadObj.has("topic") && !payloadObj.get("topic").isJsonNull())
                ? payloadObj.get("topic").getAsString() : null;
        data.setTopic(topic);

        if (topic != null && resolver != null && payloadObj != null) {
            // P1-9 Step 3：resolver 返回 Class<? extends api.IntegrationEvent>；运行期实例必然是
            // core.IntegrationEvent 子类（TopicRegistry 扫描的就是 core 抽象类层级），下转型安全。
            Class<? extends com.orion.api.event.IntegrationEvent> apiClass = resolver.resolveType(topic);
            @SuppressWarnings("unchecked")
            Class<? extends IntegrationEvent> eventClass =
                    (Class<? extends IntegrationEvent>) apiClass;
            if (eventClass != null) {
                try {
                    IntegrationEvent payload = GsonKit.fromJson(payloadObj.toString(), eventClass);
                    data.setPayload(payload);
                } catch (Throwable t) {
                    log.warn("payload 反序列化到 {} 失败 topic={} eventId={}",
                            eventClass.getName(), topic, data.getEventId(), t);
                }
            } else {
                log.warn("topic 未在 TypeResolver 注册，无法 typed dispatch topic={} eventId={}",
                        topic, data.getEventId());
            }
        }

        return data;
    }
}
