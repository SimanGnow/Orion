package com.orion.it.event;

import com.orion.api.event.Delivery;
import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.MessageHeaders;
import com.orion.event.core.metadata.MetadataResolver;
import com.orion.it.violation.DistributedNoTopicEvent;
import com.orion.it.violation.DualTopicEvent;
import com.orion.test.event.MessageHeadersAssert;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P3-2a {@link MetadataResolver} 单测：默认值红线 + {@code @Published} 解析 + {@code partitionKey} 派生 +
 * {@code @Published.topic} 优先级（验收 ①②③④）。
 *
 * <p>对应 09-execution-plan-p3.md §P3-2a 验收：
 * <ul>
 *   <li>① 零元数据事件解析出 {@code delivery=LOCAL} / {@code mode=AUTO} / {@code partitionKey=arId}（默认值红线）。</li>
 *   <li>② 有 {@code arId} → {@code partitionKey=arId}，无 {@code arId}（集成事件）→ 回退 {@code event_id}。</li>
 *   <li>③ {@code @Published(delivery=DISTRIBUTED, topic="order")} 正确解析为 headers；
 *       同时存在 {@code @Subscribe}/类名时 {@code @Published.topic} 优先级最高。</li>
 *   <li>④ {@code @Published(delivery=LOCAL)} 不需 topic、{@code @Published(delivery≠LOCAL)} 必有显式
 *       {@code @Published.topic}（不回退 @Subscribe/类名，10 §7.4.2 红线，缺失 fail-fast 交 P3-2b）。</li>
 * </ul>
 */
@DisplayName("P3-2a MetadataResolver: 默认值红线 + @Published 解析 + partitionKey 派生 + topic 优先级")
class MetadataResolverTest {

    private final MetadataResolver resolver = new MetadataResolver();

    // ── ① 默认值红线：零元数据事件 ──────────────────────────────────

    @Test
    @DisplayName("① 零元数据事件（无 @Published）→ delivery=LOCAL / mode=AUTO / partitionKey=arId / 无 topic / 无 schemaVersion")
    void zeroMetadataEventResolvesToDefaults() {
        MessageHeaders headers = resolver.resolve(DefaultTopicEvent.class, "ar-1", "evt-1");

        MessageHeadersAssert.assertThat(headers)
                .hasDelivery(Delivery.LOCAL)
                .hasMode(EventProcessingMode.AUTO)
                .hasPartitionKey("ar-1")
                .hasNoTopic()
                .hasNoSchemaVersion();
    }

    @Test
    @DisplayName("① @Published(delivery=LOCAL)（显式 LOCAL）→ delivery=LOCAL / mode=AUTO / 无 topic")
    void publishedLocalResolvesToDefaults() {
        MessageHeaders headers = resolver.resolve(PublishedLocalEvent.class, "ar-1", "evt-1");

        MessageHeadersAssert.assertThat(headers)
                .hasDelivery(Delivery.LOCAL)
                .hasMode(EventProcessingMode.AUTO)
                .hasNoTopic();
    }

    // ── ② partitionKey 派生（P2-6 stream_id 口径） ─────────────────

    @Test
    @DisplayName("② 有 arId → partitionKey=arId")
    void partitionKeyPrefersArId() {
        MessageHeaders headers = resolver.resolve(DefaultTopicEvent.class, "ar-42", "evt-1");

        MessageHeadersAssert.assertThat(headers).hasPartitionKey("ar-42");
    }

    @Test
    @DisplayName("② 无 arId（集成事件）→ partitionKey 回退 event_id（非 null）")
    void partitionKeyFallsBackToEventId() {
        MessageHeaders headers = resolver.resolve(DefaultTopicEvent.class, null, "evt-fallback");

        MessageHeadersAssert.assertThat(headers).hasPartitionKey("evt-fallback");
    }

    @Test
    @DisplayName("② arId 空白 → partitionKey 回退 event_id（isBlank 语义，对齐 P2-6）")
    void partitionKeyFallsBackOnBlankArId() {
        MessageHeaders headers = resolver.resolve(DefaultTopicEvent.class, "   ", "evt-blank");

        MessageHeadersAssert.assertThat(headers).hasPartitionKey("evt-blank");
    }

    // ── ③ @Published 解析 + topic 优先级 ───────────────────────────

    @Test
    @DisplayName("③ @Published(delivery=DISTRIBUTED, topic=\"order.published\", mode=SYNC) → headers 反映注解值 + schemaVersion 来自 @RegisteredEvent.version")
    void publishedDistributedResolvesToHeaders() {
        MessageHeaders headers = resolver.resolve(PublishedDistributedEvent.class, "ar-1", "evt-1");

        MessageHeadersAssert.assertThat(headers)
                .hasDelivery(Delivery.DISTRIBUTED)
                .hasMode(EventProcessingMode.SYNC)
                .hasTopic("order.published")
                .hasSchemaVersion(2)
                .hasPartitionKey("ar-1");
    }

    @Test
    @DisplayName("③ @Published.topic 优先级最高——同时存在 @Subscribe(\"subscribe.second\") 时取 @Published.topic")
    void publishedTopicBeatsSubscribe() {
        MessageHeaders headers = resolver.resolve(DualTopicEvent.class, "ar-1", "evt-1");

        MessageHeadersAssert.assertThat(headers)
                .hasDelivery(Delivery.DISTRIBUTED)
                .hasTopic("published.first");
    }

    // ── ④ topic 红线（delivery≠LOCAL 必显式 @Published.topic） ──────

    @Test
    @DisplayName("④ @Published(delivery=LOCAL) → 无 topic header（不需要 topic）")
    void localDeliveryDoesNotRequireTopic() {
        MessageHeaders headers = resolver.resolve(PublishedLocalEvent.class, "ar-1", "evt-1");

        MessageHeadersAssert.assertThat(headers)
                .hasDelivery(Delivery.LOCAL)
                .hasNoTopic();
    }

    @Test
    @DisplayName("④ @Published(delivery=DISTRIBUTED) 缺 topic → headers 不含 topic（fail-fast 交 P3-2b 启动校验）")
    void distributedDeliveryMissingTopicDoesNotFailFastInResolver() {
        // P3-2a resolver 不 fail-fast（fail-fast 是 P3-2b 启动校验器的职责）；
        // 本测试断言 resolver 行为：缺 topic 时 topic header 不写入（null），调用方可识别。
        MessageHeaders headers = resolver.resolve(DistributedNoTopicEvent.class, "ar-1", "evt-1");

        MessageHeadersAssert.assertThat(headers)
                .hasDelivery(Delivery.DISTRIBUTED)
                .hasNoTopic();
    }

    // ── DomainEvent（非 IntegrationEvent）也支持 ──────────────────

    @Test
    @DisplayName("DomainEvent + @Published(delivery=LOCAL) → delivery=LOCAL / partitionKey=arId / schemaVersion 来自 @RegisteredEvent")
    void domainEventWithPublishedResolves() {
        MessageHeaders headers = resolver.resolve(PublishedDomainEvent.class, "ar-1", "evt-1");

        MessageHeadersAssert.assertThat(headers)
                .hasDelivery(Delivery.LOCAL)
                .hasMode(EventProcessingMode.AUTO)
                .hasPartitionKey("ar-1")
                .hasSchemaVersion(1)
                .hasNoTopic();
    }

    // ── fixture: @Published(DISTRIBUTED) 缺 topic ──────────────────
    // GA-0a：DistributedNoTopicEvent 已迁到 com.orion.it.violation 兄弟包（避免污染同包 IT 扫描——
    // ClassPathScanningCandidateComponentProvider 递归扫描子包，子包选址无效，详见 DistributedNoTopicEvent 类注释）。本测试 import 引用。
}