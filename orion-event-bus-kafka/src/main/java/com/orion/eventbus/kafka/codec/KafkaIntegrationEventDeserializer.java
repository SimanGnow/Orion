package com.orion.eventbus.kafka.codec;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.integration.SimpleBrokerPosition;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Kafka record -> typed 集成事件反序列化器。
 *
 * <p>版本化 record 通过 Kafka header 携带 eventType/schemaVersion，并经
 * {@link EventJsonCodec#decodeToLatest} upgrade-on-read；无完整版本 header（header 缺失或值为 null）的 legacy record
 * 通过 Kafka topic -> {@link IntegrationEventTypeResolver} 解码。版本化解码失败不会退化到
 * legacy，避免升级链异常时 silent data downgrade。
 */
@Slf4j
public final class KafkaIntegrationEventDeserializer {

    static final String EVENT_TYPE_HEADER = "eventType";
    static final String SCHEMA_VERSION_HEADER = "schemaVersion";

    private final EventJsonCodec codec;
    private final String topicPrefix;

    public KafkaIntegrationEventDeserializer(EventJsonCodec codec) {
        this(codec, "");
    }

    public KafkaIntegrationEventDeserializer(EventJsonCodec codec, String topicPrefix) {
        this.codec = codec;
        this.topicPrefix = topicPrefix == null ? "" : topicPrefix;
    }

    public KafkaReceivedIntegrationEventData deserialize(
            ConsumerRecord<String, String> record,
            IntegrationEventTypeResolver resolver) {
        KafkaReceivedIntegrationEventData data = new KafkaReceivedIntegrationEventData();
        if (record == null) {
            return data;
        }
        data.setTopic(resolveLogicalTopic(record.topic()));
        // C3a: 从 ConsumerRecord 构造 BrokerPosition（shard = kafka:<topic>:<partition>，position = offset）
        data.setBrokerPosition(SimpleBrokerPosition.kafka(record.topic(), record.partition(), record.offset()));
        if (record.value() == null || record.value().isBlank()) {
            return data;
        }

        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(record.value());
            if (!parsed.isJsonObject()) {
                log.warn("Kafka 集成事件 envelope 不是 JsonObject topic={} partition={} offset={}",
                        record.topic(), record.partition(), record.offset());
                return data;
            }
            root = parsed.getAsJsonObject();
        } catch (Throwable t) {
            log.warn("Kafka 集成事件 envelope JSON 解析失败 topic={} partition={} offset={}",
                    record.topic(), record.partition(), record.offset(), t);
            return data;
        }

        return deserialize(record, root, resolver, data);
    }

    KafkaReceivedIntegrationEventData deserialize(
            ConsumerRecord<String, String> record,
            JsonObject root,
            IntegrationEventTypeResolver resolver) {
        KafkaReceivedIntegrationEventData data = new KafkaReceivedIntegrationEventData();
        data.setTopic(resolveLogicalTopic(record.topic()));
        data.setBrokerPosition(SimpleBrokerPosition.kafka(record.topic(), record.partition(), record.offset()));
        return deserialize(record, root, resolver, data);
    }

    private KafkaReceivedIntegrationEventData deserialize(
            ConsumerRecord<String, String> record,
            JsonObject root,
            IntegrationEventTypeResolver resolver,
            KafkaReceivedIntegrationEventData data) {
        readMetadata(root, data);
        JsonObject payload = root.has("payload") && root.get("payload").isJsonObject()
                ? root.getAsJsonObject("payload") : null;
        if (payload == null) {
            return data;
        }

        Header eventTypeHeader = record.headers().lastHeader(EVENT_TYPE_HEADER);
        Header schemaVersionHeader = record.headers().lastHeader(SCHEMA_VERSION_HEADER);
        String eventType = headerValue(eventTypeHeader);
        String schemaVersion = headerValue(schemaVersionHeader);
        if (eventType != null && schemaVersion != null) {
            decodeVersioned(record, payload, eventType, schemaVersion, data);
            return data;
        }

        decodeLegacy(record, payload, resolver, data);
        return data;
    }

    private void decodeVersioned(
            ConsumerRecord<String, String> record,
            JsonObject payload,
            String eventType,
            String schemaVersion,
            KafkaReceivedIntegrationEventData data) {
        try {
            Object upgraded = codec.decodeToLatest(payload.toString(), eventType, Integer.parseInt(schemaVersion));
            data.setPayload((IntegrationEvent) upgraded);
        } catch (Throwable t) {
            log.error("Kafka versioned 事件升级解码失败，不退化 legacy topic={} eventType={} schemaVersion={} eventId={}",
                    record.topic(), eventType, schemaVersion, data.getEventId(), t);
        }
    }

    private void decodeLegacy(
            ConsumerRecord<String, String> record,
            JsonObject payload,
            IntegrationEventTypeResolver resolver,
            KafkaReceivedIntegrationEventData data) {
        if (resolver == null) {
            return;
        }

        Class<? extends com.orion.api.event.IntegrationEvent> apiClass = resolver.resolveType(data.getTopic());
        if (apiClass == null) {
            log.warn("Kafka topic 未在 TypeResolver 注册 topic={} eventId={}", record.topic(), data.getEventId());
            return;
        }
        if (!IntegrationEvent.class.isAssignableFrom(apiClass)) {
            // resolver 合法返回仅实现 api 契约、未继承 core IntegrationEvent 的类；codec.decode 目标类型绑定 core，
            // 直接 decode 会 CCE 且被误标为「反序列化失败」。此处提前判定并给出准确诊断（P2 review followup）。
            log.warn("Kafka topic 解析类型未继承 core IntegrationEvent，跳过 legacy 解码 topic={} type={} eventId={}",
                    record.topic(), apiClass.getName(), data.getEventId());
            return;
        }
        Class<? extends IntegrationEvent> eventClass = apiClass.asSubclass(IntegrationEvent.class);

        try {
            data.setPayload(codec.decode(payload.toString(), eventClass));
        } catch (Throwable t) {
            log.warn("Kafka payload 反序列化到 {} 失败 topic={} eventId={}",
                    eventClass.getName(), record.topic(), data.getEventId(), t);
        }
    }

    private static void readMetadata(JsonObject root, KafkaReceivedIntegrationEventData data) {
        if (root.has("eventId") && !root.get("eventId").isJsonNull()) {
            data.setEventId(root.get("eventId").getAsString());
        }
        if (root.has("timestamp") && !root.get("timestamp").isJsonNull()) {
            try {
                data.setTimestamp(Instant.parse(root.get("timestamp").getAsString()));
            } catch (Throwable ignored) {
                // Timestamp is diagnostic metadata and must not block typed dispatch.
            }
        }
    }

    /** Kafka header 值可合法为 null（{@code RecordHeader} 仅校验 key）；null 视同 header 缺失走 legacy 分支。 */
    private static String headerValue(Header header) {
        if (header == null || header.value() == null) {
            return null;
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }

    private String resolveLogicalTopic(String recordTopic) {
        if (!topicPrefix.isEmpty() && recordTopic.startsWith(topicPrefix)) {
            return recordTopic.substring(topicPrefix.length());
        }
        return recordTopic;
    }
}
