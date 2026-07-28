package com.orion.it.event;

import com.orion.event.core.integration.DefaultTopicResolver;
import com.orion.event.core.integration.TopicResolver;
import com.orion.it.violation.DualTopicEvent;
import com.orion.it.violation.PublishedDistributedBlankTopicEvent;
import com.orion.it.violation.PublishedDistributedNoTopicWithSubscribeEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P3-1b + P3-2a {@link DefaultTopicResolver} 单测：验证 event-core 默认实现解析优先级链
 * （{@code @Published.topic}（P3-2a 最高）→ {@code api.@Subscribe} → null）。
 *
 * <p>默认 resolver 只读 API {@code @Subscribe}，不做类名兜底
 * （类名兜底由 {@code RedisEventBus} publish 链的 {@code payload.getTopic()} fallback 负责，
 * 见 {@code RedisEventBusTopicResolverStandaloneIT}）。
 *
 * @see TopicResolver
 * @see DefaultTopicResolver
 */
@DisplayName("P3-1b + P3-2a DefaultTopicResolver: @Published.topic 最高 → api.@Subscribe → null")
class TopicResolverTest {

    private final TopicResolver resolver = new DefaultTopicResolver();

    @Test
    @DisplayName("① api.@Subscribe 自定义 topic → 命中")
    void resolveApiSubscribeTopic() {
        assertThat(resolver.resolveTopic(ApiSubscribeEvent.class)).isEqualTo("api.subscribe.topic");
    }

    @Test
    @DisplayName("② 无 @Subscribe → 返回 null（类名兜底交 RedisEventBus getTopic() fallback）")
    void noSubscribeReturnsNull() {
        assertThat(resolver.resolveTopic(DefaultTopicEvent.class)).isNull();
    }

    @Test
    @DisplayName("③ api.@Subscribe 命中即返回，不触发类名兜底")
    void apiSubscribeBeatsClassName() {
        assertThat(resolver.resolveTopic(DualAnnotationEvent.class)).isEqualTo("dual.api.first");
    }

    @Test
    @DisplayName("④ IntegrationEvent 构造期仅使用 api.@Subscribe，未标注时保留类名 topic")
    void integrationEventInitializesApiSubscribeOrClassNameTopic() {
        assertThat(new ApiSubscribeEvent().getTopic()).isEqualTo("api.subscribe.topic");
        assertThat(new DefaultTopicEvent().getTopic()).isNotBlank();
        assertThat(new BlankTopicEvent().getTopic()).isNotBlank().isNotEqualTo("   ");
    }

    @Test
    @DisplayName("⑤ null eventClass → 返回 null（调用方回退 getTopic()）")
    void nullEventClassReturnsNull() {
        assertThat(resolver.resolveTopic(null)).isNull();
    }

    @Test
    @DisplayName("⑥ api.@Subscribe(空白值) → 返回 null（isBlank 语义，等价旧构造函数 StringUtils.isNotBlank fallback）")
    void blankSubscribeValueFallsBack() {
        assertThat(resolver.resolveTopic(BlankTopicEvent.class)).isNull();
    }

    // ── P3-2a：@Published.topic 最高优先级 ──────────────────────────

    @Test
    @DisplayName("⑦ @Published(topic) → 命中（P3-2a 最高优先级）")
    void publishedTopicResolved() {
        assertThat(resolver.resolveTopic(PublishedDistributedEvent.class))
                .isEqualTo("order.published");
    }

    @Test
    @DisplayName("⑧ @Published(topic) + @Subscribe 同时存在 → @Published.topic 优先（验收③）")
    void publishedTopicBeatsSubscribe() {
        assertThat(resolver.resolveTopic(DualTopicEvent.class))
                .isEqualTo("published.first");
    }

    @Test
    @DisplayName("⑨ @Published(delivery=LOCAL) 无 topic → 返回 null（delivery=LOCAL 不需要 topic）")
    void publishedLocalWithoutTopicReturnsNull() {
        assertThat(resolver.resolveTopic(PublishedLocalEvent.class)).isNull();
    }

    // ── P3-2a review followup：@Published 事件不回退 @Subscribe/类名 ──

    @Test
    @DisplayName("⑩ @Published(DISTRIBUTED) 缺 topic + @Subscribe 存在 → 返回 null（不回退 @Subscribe，10 §7.4.2 红线）")
    void publishedDistributedMissingTopicDoesNotFallBackToSubscribe() {
        assertThat(resolver.resolveTopic(PublishedDistributedNoTopicWithSubscribeEvent.class))
                .as("@Published 事件缺 topic 不应回退 @Subscribe 值")
                .isNull();
    }

    @Test
    @DisplayName("⑪ @Published(DISTRIBUTED, topic=\"   \") 空白 topic → 返回 null（isBlank 语义，不生成空白 topic）")
    void publishedDistributedBlankTopicReturnsNull() {
        assertThat(resolver.resolveTopic(PublishedDistributedBlankTopicEvent.class))
                .as("@Published.topic 空白值应视为缺失，返回 null")
                .isNull();
    }
}
