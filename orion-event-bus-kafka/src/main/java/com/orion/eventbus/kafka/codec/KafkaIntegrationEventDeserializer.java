package com.orion.eventbus.kafka.codec;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Kafka record -> typed 集成事件反序列化器。
 *
 * <p>版本化 record 通过 Kafka header 携带 eventType/schemaVersion，并经
 * {@link EventJsonCodec#decodeToLatest} upgrade-on-read；无完整版本 header 的 legacy record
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

        readMetadata(root, data);
        JsonObject payload = root.has("payload") && root.get("payload").isJsonObject()
                ? root.getAsJsonObject("payload") : null;
        if (payload == null) {
            return data;
        }

        Header eventTypeHeader = record.headers().lastHeader(EVENT_TYPE_HEADER);
        Header schemaVersionHeader = record.headers().lastHeader(SCHEMA_VERSION_HEADER);
        if (eventTypeHeader != null && schemaVersionHeader != null) {
            decodeVersioned(record, payload, eventTypeHeader, schemaVersionHeader, data);
            return data;
        }

        decodeLegacy(record, payload, resolver, data);
        return data;
    }

    private void decodeVersioned(
            ConsumerRecord<String, String> record,
            JsonObject payload,
            Header eventTypeHeader,
            Header schemaVersionHeader,
            KafkaReceivedIntegrationEventData data) {
        String eventType = headerValue(eventTypeHeader);
        String schemaVersion = headerValue(schemaVersionHeader);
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
        @SuppressWarnings("unchecked")
        Class<? extends IntegrationEvent> eventClass = (Class<? extends IntegrationEvent>) apiClass;
        if (eventClass == null) {
            log.warn("Kafka topic 未在 TypeResolver 注册 topic={} eventId={}", record.topic(), data.getEventId());
            return;
        }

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

    private static String headerValue(Header header) {
        return new String(header.value(), StandardCharsets.UTF_8);
    }

    private String resolveLogicalTopic(String recordTopic) {
        if (!topicPrefix.isEmpty() && recordTopic.startsWith(topicPrefix)) {
            return recordTopic.substring(topicPrefix.length());
        }
        return recordTopic;
    }
}
