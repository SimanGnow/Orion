package com.orion.it.event;

import com.orion.event.core.integration.DefaultTopicResolver;
import com.orion.event.core.integration.TopicResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P3-1b {@link DefaultTopicResolver} 单测：验证 event-core 默认实现仅读 {@code api.@Subscribe}，
 * 不读 legacy {@code core.@Subscribe}（event-core enforcer 不允许依赖 core 注解）、不做类名兜底
 * （类名兜底由 {@code RedisEventBus} publish 链的 {@code payload.getTopic()} fallback 负责，
 * 见 {@code RedisEventBusTopicResolverStandaloneIT}）。
 *
 * @see TopicResolver
 * @see DefaultTopicResolver
 */
@DisplayName("P3-1b DefaultTopicResolver: 仅读 api.@Subscribe（event-core enforcer 纯度）")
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
    @DisplayName("③ legacy core.@Subscribe 不被识别 → 返回 null（legacy topic 由 TopicRegistry 装饰器 / getTopic() fallback 兜底）")
    void defaultResolverDoesNotReadLegacyCoreSubscribe() {
        assertThat(resolver.resolveTopic(LegacyCoreSubscribeEvent.class)).isNull();
    }

    @Test
    @DisplayName("④ api.@Subscribe 命中即返回，不触发类名兜底")
    void apiSubscribeBeatsClassName() {
        assertThat(resolver.resolveTopic(DualAnnotationEvent.class)).isEqualTo("dual.api.first");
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
}
