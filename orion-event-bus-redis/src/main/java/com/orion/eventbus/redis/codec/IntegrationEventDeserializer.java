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
 *
 * <p><b>P2-8 review followup [P1]</b>：本类由 {@code static} 工具改为<b>实例持有注入的 {@link EventJsonCodec}</b>，
 * 不再内部硬编码 {@code new GsonEventJsonCodec()}。这样 listener / recovery 生产反序列化路径使用装配的 codec bean
 * （含业务自定义 codec / P2-4 registry / P2-5 upgrader），与发布侧 {@code RedisEventBus} 一致。</p>
 *
 * <p><b>P2-11 dual-path</b>：envelope 根含 {@code eventType} + {@code schemaVersion}（versioned，由 {@code RedisEventBus}
 * 对 {@code @RegisteredEvent} 事件注入）→ 经 {@link EventJsonCodec#decodeToLatest} 升级到最新版本再反序列化
 * （registry 升级链 + 类型路由）；无版本字段（legacy / 旧在途 / 未注解事件）→ 沿用 {@code topic→TypeResolver→decode}
 * 路径不升级。<b>versioned 失败不退化到 legacy</b>（registry 误配 / 类型未注册 / 升级链缺环时退化会按旧类反序列化造成
 * silent data downgrade）—— 与「topic 未注册」一致：留 payload 为 null，listener 保留 PEL → recovery → DLQ。
 * legacy 分支仅服务无版本旧消息。</p>
 */
@Slf4j
public final class IntegrationEventDeserializer {

    /** 注入的事件 JSON codec（event-bus-redis 自持 Gson；envelope 树解析仍用 JsonParser）。 */
    private final EventJsonCodec codec;

    public IntegrationEventDeserializer(EventJsonCodec codec) {
        this.codec = codec;
    }

    /**
     * 把 JSON envelope 反序列化为带 typed payload 的 {@link ReceivedIntegrationEventData}。
     *
     * @param json     Stream payload JSON（envelope：{"eventId":..., "payload":{...}, "timestamp":...}）
     * @param resolver topic→class 解析器；null 时仅填元数据，payload 为 null
     */
    public ReceivedIntegrationEventData deserialize(String json,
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

        return deserialize(root, resolver);
    }

    ReceivedIntegrationEventData deserialize(
            JsonObject root,
            com.orion.event.core.integration.IntegrationEventTypeResolver resolver) {
        ReceivedIntegrationEventData data = new ReceivedIntegrationEventData();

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

        // P2-11 versioned 分支：根含 eventType + schemaVersion → 经 registry 升级到最新版本再反序列化
        String envEventType = (root.has("eventType") && !root.get("eventType").isJsonNull())
                ? root.get("eventType").getAsString() : null;
        Integer envSchemaVersion = (root.has("schemaVersion") && !root.get("schemaVersion").isJsonNull())
                ? root.get("schemaVersion").getAsInt() : null;
        if (envEventType != null && envSchemaVersion != null && envSchemaVersion > 0 && payloadObj != null) {
            try {
                Object upgraded = codec.decodeToLatest(payloadObj.toString(), envEventType, envSchemaVersion);
                data.setPayload((IntegrationEvent) upgraded);
            } catch (Throwable t) {
                // P2-11 followup [P1]：versioned 解码失败<b>不退化 legacy</b>——会让新版本 envelope 在 registry 误配 /
                // 类型未注册 / 升级链缺环时被 legacy topic→TypeResolver 按旧类反序列化，造成 silent data downgrade
                // （丢失升级器应补的字段）。此处与「topic 未注册」语义一致：payload 留 null，listener 不 ACK 保留 PEL → recovery → DLQ。
                log.error("versioned envelope 升级解码失败，保留 PEL 等 recovery → DLQ eventType={} fromVersion={} eventId={}",
                        envEventType, envSchemaVersion, data.getEventId(), t);
            }
            return data;
        }

        // legacy 分支：envelope 无版本字段（旧在途 / 未注解事件）-> topic->TypeResolver->decode（不升级）
        if (topic != null && resolver != null && payloadObj != null) {
            Class<? extends com.orion.api.event.IntegrationEvent> apiClass = resolver.resolveType(topic);
            if (apiClass == null) {
                log.warn("topic 未在 TypeResolver 注册，无法 typed dispatch topic={} eventId={}",
                        topic, data.getEventId());
            } else if (!IntegrationEvent.class.isAssignableFrom(apiClass)) {
                // 2.1-K6 D5（对齐 Kafka decodeLegacy，README #11）：resolver 合法返回仅实现 api 契约、未继承
                // core IntegrationEvent 的类；codec.decode 目标类型绑定 core，直接 decode 会 CCE 且被误标「反序列化失败」。
                // 提前判定给准确诊断，跳过 decode（与 Kafka 侧等价，无 unchecked CCE 误标）。
                log.warn("topic 解析类型未继承 core IntegrationEvent，跳过 legacy 解码 topic={} type={} eventId={}",
                        topic, apiClass.getName(), data.getEventId());
            } else {
                Class<? extends IntegrationEvent> eventClass = apiClass.asSubclass(IntegrationEvent.class);
                try {
                    IntegrationEvent payload = codec.decode(payloadObj.toString(), eventClass);
                    data.setPayload(payload);
                } catch (Throwable t) {
                    log.warn("payload 反序列化到 {} 失败 topic={} eventId={}",
                            eventClass.getName(), topic, data.getEventId(), t);
                }
            }
        }

        return data;
    }
}
