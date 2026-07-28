package com.orion.it.kafka;

import com.orion.api.event.data.IntegrationEventData;
import com.orion.core.event.integration.IntegrationEvent;
import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.TopicResolver;
import com.orion.eventbus.kafka.KafkaEventBus;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import com.orion.it.event.ApiSubscribeEvent;
import com.orion.it.event.DefaultTopicEvent;
import com.orion.it.event.PublishedDistributedEvent;
import com.orion.it.violation.PublishedDistributedNoTopicWithSubscribeEvent;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 2.1-K2 {@link KafkaEventBus} 发布路径单测（验收 ①~⑥）。
 *
 * <p>Mock {@link KafkaTemplate}（非 Testcontainers--真容器端到端归 K6 Fidelity IT），捕获 {@link ProducerRecord}
 * 验证 topic / partitionKey / headers / payload / 返回。复用 {@code com.orion.it.event} 下既有 fixture
 * （{@link PublishedDistributedEvent} @Published+@RegisteredEvent / {@link ApiSubscribeEvent} @Subscribe /
 * {@link DefaultTopicEvent} 类名兜底），与 redis 路径对拍。
 *
 * <p>Mockito 合法使用（mock KafkaTemplate / SendResult / RecordMetadata），与 {@code StarterJpaAutoConfigurationTest}
 * 同性质；K1 review P2 仅针对「无 mock 却触发 Mockito」的轻测试，本测试有真实 mock 依赖。
 */
@DisplayName("2.1-K2 KafkaEventBus 发布路径")
@ExtendWith(MockitoExtension.class)
// LENIENT：@BeforeEach 的 kafkaTemplate.send / RecordMetadata stub 为多数用例共享；
// ④b fail-fast 用例 publish 在 send 前抛异常、不触 send，故共享 stub 在该用例未用，LENIENT 容忍。
@MockitoSettings(strictness = Strictness.LENIENT)
class KafkaEventBusPublishTest {

    /** stub resolver 固定返回值--区别于任何 fixture 自身 topic（@Published="order.published" / @Subscribe="api.subscribe.topic"）。 */
    private static final String STUB_TOPIC = "k2.stub.override.topic";

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private KafkaEventBusProperties properties;
    private EventJsonCodec codec;

    /** bus 用 DefaultTopicResolver（null provider -> 惰性 new DefaultTopicResolver）。 */
    private KafkaEventBus bus;

    @BeforeEach
    void setUp() {
        properties = new KafkaEventBusProperties(); // topicPrefix="" 默认
        codec = new GsonEventJsonCodec();
        bus = new KafkaEventBus(kafkaTemplate, properties, codec); // 3 参 -> null provider
        // kafkaTemplate.send(ProducerRecord) -> completed future（带 mock SendResult/RecordMetadata）。
        // 每个 publish 经 .thenApply 同步取 RecordMetadata，故 md stub 在每条用例均被使用。
        // 注意：completedSendResult() 内部含 mock()+when()，须先求值到局部变量，避免嵌套入
        // when(kafkaTemplate.send(...)).thenReturn(...) 触发 Mockito UnfinishedStubbing。
        CompletableFuture<SendResult<String, String>> sendFuture = completedSendResult();
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(sendFuture);
    }

    @SuppressWarnings("unchecked")
    private static CompletableFuture<SendResult<String, String>> completedSendResult() {
        SendResult<String, String> sr = mock(SendResult.class);
        RecordMetadata md = mock(RecordMetadata.class);
        when(md.topic()).thenReturn("order.published");
        when(md.partition()).thenReturn(3);
        when(md.offset()).thenReturn(42L);
        when(sr.getRecordMetadata()).thenReturn(md);
        return CompletableFuture.completedFuture(sr);
    }

    /** 发布并捕获（最后一次）send 的 ProducerRecord。 */
    private ProducerRecord<String, String> publishAndCapture(KafkaEventBus target, IntegrationEvent payload, String eventId) {
        return publishAndCaptureData(target, new StubEventData(eventId, payload, Instant.now()));
    }

    private ProducerRecord<String, String> publishAndCaptureData(KafkaEventBus target, StubEventData data) {
        target.publish(data);
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate, atLeast(1)).send(captor.capture());
        return captor.getValue();
    }

    @SuppressWarnings("unchecked")
    private KafkaEventBus newBusWithStubResolver() {
        return newBusWithResolver(eventClass -> STUB_TOPIC);
    }

    @SuppressWarnings("unchecked")
    private KafkaEventBus newBusWithResolver(TopicResolver resolver) {
        ObjectProvider<TopicResolver> stubProvider = mock(ObjectProvider.class);
        when(stubProvider.getIfAvailable()).thenReturn(resolver);
        return new KafkaEventBus(kafkaTemplate, properties, codec, stubProvider);
    }

    // ---------- ① stub TopicResolver 改变 topic -> send topic 随之变（非死代码，对拍 redis 验收②） ----------
    @Test
    @DisplayName("① stub TopicResolver 覆盖事件固有 topic -> send 目标 topic = STUB_TOPIC")
    void stubTopicResolverOverridesInherentTopic() {
        ProducerRecord<String, String> rec = publishAndCapture(newBusWithStubResolver(), new PublishedDistributedEvent(), "eid-1");
        assertThat(rec.topic())
                .as("stub resolver 应让发布走 STUB_TOPIC，非事件固有 @Published.topic")
                .isEqualTo(STUB_TOPIC)
                .isNotEqualTo("order.published");
    }

    @Test
    @DisplayName("① custom resolver 接管空 @Published.topic；空白值原样作为 Kafka topic")
    void customResolverOwnsBlankPublishedTopicIncludingWhitespace() {
        ProducerRecord<String, String> custom = publishAndCapture(
                newBusWithResolver(eventClass -> "sr3b.kafka.custom"),
                new PublishedDistributedNoTopicWithSubscribeEvent(), "eid-blank-custom");
        assertThat(custom.topic()).isEqualTo("sr3b.kafka.custom");

        ProducerRecord<String, String> whitespace = publishAndCapture(
                newBusWithResolver(eventClass -> "   "),
                new PublishedDistributedNoTopicWithSubscribeEvent(), "eid-blank-whitespace");
        assertThat(whitespace.topic()).isEqualTo("   ");
    }

    @Test
    @DisplayName("① custom resolver 返回 null 或空串时，空 @Published.topic 仍 fail-fast")
    void nullAndEmptyCustomResolverTopicsPreservePublishedFailFast() {
        assertPublishedMissingTopicFails(newBusWithResolver(eventClass -> null), "eid-null");
        assertPublishedMissingTopicFails(newBusWithResolver(eventClass -> ""), "eid-empty");
    }

    private void assertPublishedMissingTopicFails(KafkaEventBus target, String eventId) {
        CompletableFuture<String> result = target.publish(new StubEventData(
                eventId, new PublishedDistributedNoTopicWithSubscribeEvent(), Instant.now()));

        assertThat(result).isCompletedExceptionally();
        assertThatThrownBy(result::join)
                .hasCauseInstanceOf(IllegalStateException.class)
                .hasMessageContaining("缺失 topic");
    }

    // ---------- ② @Published.topic / @Subscribe / 类名兜底 解析与 redis 等价 ----------
    @Test
    @DisplayName("② @Published.topic / @Subscribe / 类名兜底 解析（DefaultTopicResolver，对拍 redis）")
    void resolvesTopicViaPublishedSubscribeClassname() {
        // @Published.topic（DefaultTopicResolver 最高优先级）
        assertThat(publishAndCapture(bus, new PublishedDistributedEvent(), "eid-p").topic())
                .isEqualTo("order.published");
        // api @Subscribe
        assertThat(publishAndCapture(bus, new ApiSubscribeEvent(), "eid-s").topic())
                .isEqualTo("api.subscribe.topic");
        // 类名兜底（无 @Published/@Subscribe -> resolver null -> fallback payload.getTopic()）
        DefaultTopicEvent defaultTopicEvent = new DefaultTopicEvent();
        assertThat(publishAndCapture(bus, defaultTopicEvent, "eid-d").topic())
                .isEqualTo(defaultTopicEvent.getTopic());
    }

    // ---------- ③ @RegisteredEvent -> record header 含 eventType/schemaVersion；未注解不含 ----------
    @Test
    @DisplayName("③ @RegisteredEvent 事件 record header 含 eventType/schemaVersion；未注解事件不含")
    void registeredEventWritesVersionedHeaders() {
        // @RegisteredEvent(type="order.published", version=2)
        ProducerRecord<String, String> versioned = publishAndCapture(bus, new PublishedDistributedEvent(), "eid-r");
        assertThat(headerValue(versioned.headers(), "eventType")).isEqualTo("order.published".getBytes(StandardCharsets.UTF_8));
        assertThat(headerValue(versioned.headers(), "schemaVersion")).isEqualTo("2".getBytes(StandardCharsets.UTF_8));

        // 非 @RegisteredEvent（ApiSubscribeEvent 无 @RegisteredEvent）-> 无 version header（未版本化分支）
        ProducerRecord<String, String> unversioned = publishAndCapture(bus, new ApiSubscribeEvent(), "eid-n");
        assertThat(headerValue(unversioned.headers(), "eventType")).isNull();
        assertThat(headerValue(unversioned.headers(), "schemaVersion")).isNull();
    }

    // ---------- ④ partitionKey = arId -> event_id（非 null，Kafka 同分区保序前提） ----------
    @Test
    @DisplayName("④ partitionKey：arId 非空用 arId、arId 缺失回退 event_id（非 null）")
    void partitionKeyArIdThenEventId() {
        // arId 缺失（PublishedDistributedEvent.getArId()=null）-> event_id
        assertThat(publishAndCapture(bus, new PublishedDistributedEvent(), "eid-fallback").key())
                .isEqualTo("eid-fallback");
        // arId 非空 -> arId
        AggregateBackedEvent agg = new AggregateBackedEvent();
        assertThat(publishAndCapture(bus, agg, "eid-agg").key())
                .isEqualTo(agg.getArId())
                .isNotNull();
        // arId 空白（"   "）-> 回退 event_id（对齐 MetadataResolver !isBlank() 口径，2.1-K2 review P2）
        assertThat(publishAndCapture(bus, new BlankArIdEvent(), "eid-blank-arid").key())
                .isEqualTo("eid-blank-arid");
    }

    // ---------- ④b arId 与 event_id 均空白 -> fail-fast（K2 review P2，避免 Kafka key 静默 null） ----------
    @Test
    @DisplayName("④b arId 缺失 + event_id 空白 -> publish 返回 failedFuture（fail-fast，不静默发 null key）")
    void partitionKeyFailFastWhenEventIdBlank() {
        CompletableFuture<String> result = bus.publish(
                new StubEventData("   ", new PublishedDistributedEvent(), Instant.now()));
        assertThat(result).isCompletedExceptionally();
        assertThatThrownBy(result::join)
                .hasCauseInstanceOf(IllegalStateException.class)
                .hasMessageContaining("partitionKey");
    }

    // ---------- ⑤ 序列化经 EventJsonCodec，payload 与 redis 路径字节等价（同 codec） ----------
    @Test
    @DisplayName("⑤ kafka GsonEventJsonCodec.encode 与 redis 版字节等价；发布 payload == codec.encode（metadata 在 header 不污染 JSON）")
    void codecEncodeByteEquivalentToRedis() {
        StubEventData data = new StubEventData("eid-5", new PublishedDistributedEvent(), Instant.now());
        // kafka codec vs redis codec（同 Gson 配置 -> 字节等价）
        assertThat(new GsonEventJsonCodec().encode(data))
                .isEqualTo(new com.orion.eventbus.redis.codec.GsonEventJsonCodec().encode(data));
        // 发布 payload == codec.encode（同一 data 实例；Design D：metadata 在 header 不污染 JSON payload）
        ProducerRecord<String, String> rec = publishAndCaptureData(bus, data);
        assertThat(rec.value()).isEqualTo(new GsonEventJsonCodec().encode(data));
    }

    // ---------- ⑥ 同步签名、CompletableFuture 返回、无 Reactor ----------
    @Test
    @DisplayName("⑥ publish 返回 CompletableFuture（SendResult -> topic-partition-offset），无 Reactor（ArchUnit 守卫）")
    void publishReturnsCompletableFutureWithBrokerReceipt() {
        CompletableFuture<String> result = bus.publish(new StubEventData("eid-6", new PublishedDistributedEvent(), Instant.now()));
        assertThat(result).isCompleted();
        // md.topic()-md.partition()-md.offset()（completedSendResult stub：order.published / 3 / 42）
        assertThat(result.join()).isEqualTo("order.published-3-42");
        // 无 Reactor：返回型为 CompletableFuture（非 Mono/Flux）；kafka ArchUnit allow-list 不含 reactor..，
        // KafkaEventBus 引入 reactor 即边界测试变红（K1 EVENT_BUS_KAFKA_ALLOWED_PACKAGES 守卫）。
        assertThat(result).isInstanceOf(CompletableFuture.class);
    }

    // ---------- helpers / fixtures ----------

    private static byte[] headerValue(Headers headers, String key) {
        Header h = headers.lastHeader(key);
        return h != null ? h.value() : null;
    }

    /** fixture：聚合派生事件（覆写 getArId 非 null），供 ④ partitionKey arId 分支。 */
    @com.orion.event.core.registry.RegisteredEvent(type = "agg.event", version = 1)
    static class AggregateBackedEvent extends IntegrationEvent {
        @Override
        public String getArId() {
            return "agg-id-123";
        }
    }

    /** fixture：arId 为空白（"   "），供 ④ arId 空白回退 event_id 验证（2.1-K2 review P2）。 */
    static class BlankArIdEvent extends IntegrationEvent {
        @Override
        public String getArId() {
            return "   ";
        }
    }

    /** 镜像 redis RedisEventBusTopicResolverStubIT.StubEventData。 */
    static class StubEventData implements IntegrationEventData<IntegrationEvent> {
        private final String eventId;
        private final IntegrationEvent payload;
        private final Instant timestamp;

        StubEventData(String eventId, IntegrationEvent payload, Instant timestamp) {
            this.eventId = eventId;
            this.payload = payload;
            this.timestamp = timestamp;
        }

        @Override public String getEventId() { return eventId; }
        @Override public IntegrationEvent getPayload() { return payload; }
        @Override public Instant getTimestamp() { return timestamp; }
        @Override public String getTopic() { return payload != null ? payload.getTopic() : null; }
        @Override public Class<IntegrationEvent> getType() {
            return payload != null ? (Class<IntegrationEvent>) payload.getClass() : IntegrationEvent.class;
        }
    }
}
