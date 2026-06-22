package com.orion.event.core.integration;

import com.orion.api.annotation.Subscribe;
import com.orion.api.event.IntegrationEvent;

/**
 * {@link TopicResolver} 的纯 Java 默认实现（P3-1b）。
 *
 * <p>仅读 {@link Subscribe}（{@code api.annotation.Subscribe}，新路径）——命中非空白 {@code value()} 即返回
 * （{@code isBlank()} 语义，与旧 {@code core.IntegrationEvent#resolveCustomTopic()} 的
 * {@code StringUtils.isNotBlank()} 等价，验收①对拍要求）。
 * 不读 legacy {@code com.orion.core.application.annotation.Subscribe}（event-core enforcer 不允许依赖 core 注解）、
 * 不做类名兜底（类名推断依赖 guava {@code CaseFormat} + commons-lang3，event-core enforcer 不允许）。
 *
 * <p>未命中时返回 {@code null}，由调用方（{@code RedisEventBus} publish 链）回退 {@code payload.getTopic()}
 * （{@code core.IntegrationEvent.getTopic()} 内部含完整 legacy 链 + 类名兜底）。standalone redis 场景
 * （无 starter-core 装饰 resolver）下，{@code ObjectProvider<TopicResolver>} 取不到 bean 时
 * {@code RedisEventBus} 惰性 {@code new DefaultTopicResolver()} 作为对象级兜底——仅 api @Subscribe 事件
 * 走 resolver，其余走 {@code getTopic()} fallback（行为等价旧构造函数）。
 *
 * <p>{@code @Published.topic} 最高优先级由 P3-2a 扩展接入，P3-1b 不处理。
 *
 * @see TopicResolver
 * @since P3-1b
 */
public class DefaultTopicResolver implements TopicResolver {

    @Override
    public String resolveTopic(Class<? extends IntegrationEvent> eventClass) {
        if (eventClass == null) {
            return null;
        }
        Subscribe anno = eventClass.getAnnotation(Subscribe.class);
        if (anno != null && !anno.value().isBlank()) {
            return anno.value();
        }
        return null;
    }
}
