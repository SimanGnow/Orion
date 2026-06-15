package com.orion.it.event;

import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.redis.codec.IntegrationEventDeserializer;
import com.orion.eventbus.redis.codec.ReceivedIntegrationEventData;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P2-8 review followup [P1]：证明消费侧反序列化走<b>注入的</b> {@link EventJsonCodec}，
 * 而非原 static 工具内硬编码的 {@code new GsonEventJsonCodec()}。
 *
 * <p>{@code IntegrationEventDeserializer} 已由 static 工具改为实例持注入 codec；
 * listener / recovery 经它解析（autoconfig 注入 {@code eventJsonCodec} bean），
 * 使业务自定义 codec / P2-4 registry / P2-5 upgrader 能进入生产反序列化路径。</p>
 */
class IntegrationEventDeserializerCodecTest {

    private static final String ENVELOPE =
            "{\"eventId\":\"e1\",\"payload\":{\"topic\":\"order_event\"},\"timestamp\":\"2026-01-02T03:04:05Z\"}";

    /** 探针 codec：记录 decode 调用，证明 typed payload 反序列化确实经过被注入的实例。 */
    static class RecordingCodec implements EventJsonCodec {
        String decodedJson;
        Class<?> decodedType;
        final Object payload;

        RecordingCodec(Object payload) {
            this.payload = payload;
        }

        @Override
        public String encode(Object event) {
            return "";
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T decode(String json, Class<T> type) {
            this.decodedJson = json;
            this.decodedType = type;
            return (T) payload;
        }

        @Override
        public Object decodeWithUpgrade(String json, String eventType, int fromVersion, int toVersion) {
            throw new UnsupportedOperationException("not exercised by integration-event path (topic-routed)");
        }
    }

    public static class OrderCreatedIntegrationEvent extends IntegrationEvent {
        public OrderCreatedIntegrationEvent() {
            super();
        }
    }

    @Test
    void deserializeRoutesTypedPayloadThroughInjectedCodec() {
        OrderCreatedIntegrationEvent sentinel = new OrderCreatedIntegrationEvent();
        RecordingCodec codec = new RecordingCodec(sentinel);
        IntegrationEventDeserializer deserializer = new IntegrationEventDeserializer(codec);
        IntegrationEventTypeResolver resolver =
                topic -> "order_event".equals(topic) ? OrderCreatedIntegrationEvent.class : null;

        ReceivedIntegrationEventData data = deserializer.deserialize(ENVELOPE, resolver);

        // typed payload 反序列化用的是注入的 codec（返回其 sentinel），而非内部 new 的实例
        assertThat(data.getPayload()).isSameAs(sentinel);
        assertThat(codec.decodedType).isEqualTo(OrderCreatedIntegrationEvent.class);
        assertThat(codec.decodedJson).contains("\"topic\":\"order_event\"");
        // envelope 元数据解析正常
        assertThat(data.getEventId()).isEqualTo("e1");
        assertThat(data.getTopic()).isEqualTo("order_event");
    }

    @Test
    void deserializeLeavesPayloadNullWhenTopicUnresolved() {
        RecordingCodec codec = new RecordingCodec(null);
        IntegrationEventDeserializer deserializer = new IntegrationEventDeserializer(codec);
        IntegrationEventTypeResolver resolver = topic -> null; // 未注册任何 topic

        ReceivedIntegrationEventData data = deserializer.deserialize(
                "{\"eventId\":\"e2\",\"payload\":{\"topic\":\"unknown\"}}", resolver);

        assertThat(data.getPayload()).isNull();   // 未注册 → 不派发，保留 PEL
        assertThat(codec.decodedType).isNull();   // 无类可解析 → 注入 codec 未被调用
        assertThat(data.getTopic()).isEqualTo("unknown");
    }
}
