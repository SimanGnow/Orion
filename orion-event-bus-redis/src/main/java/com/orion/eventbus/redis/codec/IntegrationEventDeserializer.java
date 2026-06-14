package com.orion.eventbus.redis.codec;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.codec.EventJsonCodec;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;

/**
 * 集成事件 JSON 反序列化工具（P2-8 由 orion-core 迁入 event-bus-redis——其唯一消费者；orion-core 自此零 Gson）。
 * <p>
 * listener / recovery scheduler 接收到 Redis Stream payload 后：
 * <ol>
 *   <li>用 {@link JsonParser} 解析 envelope 拿 {@code payload.topic}；</li>
 *   <li>用 {@link com.orion.event.core.integration.IntegrationEventTypeResolver} 查 topic → typed
 *       {@link IntegrationEvent} 子类；</li>
 *   <li>经 {@link EventJsonCodec}（{@code GsonEventJsonCodec}）反序列化 typed payload，让
 *       invoker 通过 payload.getClass() 派发到注册的 handler。</li>
 * </ol>
 * 缺失 resolver / 未注册 topic 时 {@code payload} 留 null，listener 保留 PEL 让运维感知（不静默丢弃）。
 */
@Slf4j
public final class IntegrationEventDeserializer {

    /** typed payload 反序列化经 codec 抽象（event-bus-redis 自持 Gson；envelope 树解析仍用 JsonParser）。 */
    private static final EventJsonCodec CODEC = new GsonEventJsonCodec();

    private IntegrationEventDeserializer() {
    }

    /**
     * 把 JSON envelope 反序列化为带 typed payload 的 {@link ReceivedIntegrationEventData}。
     *
     * @param json     Stream payload JSON（envelope：{"eventId":..., "payload":{...}, "timestamp":...}）
     * @param resolver topic→class 解析器；null 时仅填元数据，payload 为 null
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
            Class<? extends com.orion.api.event.IntegrationEvent> apiClass = resolver.resolveType(topic);
            @SuppressWarnings("unchecked")
            Class<? extends IntegrationEvent> eventClass = (Class<? extends IntegrationEvent>) apiClass;
            if (eventClass != null) {
                try {
                    IntegrationEvent payload = CODEC.decode(payloadObj.toString(), eventClass);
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
