package com.orion.event.core.integration;

import com.orion.api.annotation.Published;
import com.orion.api.annotation.Subscribe;
import com.orion.api.event.IntegrationEvent;

/**
 * {@link TopicResolver} 的纯 Java 默认实现（P3-1b + P3-2a 扩展）。
 *
 * <p>解析优先级链（ADR-0003 §2.2 裁决二 + §8 #16）：
 * <ol>
 *   <li>{@link Published#topic()}（最高，P3-2a 接入）——任何标注 {@code @Published} 的事件取其 {@code topic()} 非空值；
 *       {@code delivery≠LOCAL} 时必非空、缺失 fail-fast 交 P3-2b（本期 resolver 仅返回 {@code null} 让调用方回退）。</li>
 *   <li>{@link Subscribe}（{@code api.annotation.Subscribe}）——命中非空白 {@code value()} 即返回
 *       （{@code isBlank()} 语义，与旧 {@code core.IntegrationEvent#resolveCustomTopic()} 的
 *       {@code StringUtils.isNotBlank()} 等价，P3-1b 验收①对拍要求）。</li>
 *   <li>未命中返回 {@code null}，由调用方（{@code RedisEventBus} publish 链）回退 {@code payload.getTopic()}
 *       （{@code core.IntegrationEvent.getTopic()} 内部含完整 legacy 链 + 类名兜底）。</li>
 * </ol>
 *
 * <p>不读 legacy {@code com.orion.core.application.annotation.Subscribe}（event-core enforcer 不允许依赖 core 注解）、
 * 不做类名兜底（类名推断依赖 guava {@code CaseFormat} + commons-lang3，event-core enforcer 不允许）。
 *
 * <p>standalone redis 场景（无 starter-core 装饰 resolver）下，{@code ObjectProvider<TopicResolver>} 取不到 bean 时
 * {@code RedisEventBus} 惰性 {@code new DefaultTopicResolver()} 作为对象级兜底——{@code @Published.topic} / api @Subscribe
 * 事件走 resolver，其余走 {@code getTopic()} fallback（行为等价旧构造函数）。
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
        // P3-2a：@Published.topic 最高优先级（经同一 TopicResolver 参与 Redis stream topic 决策、非仅 metadata header）
        Published published = eventClass.getAnnotation(Published.class);
        if (published != null && !published.topic().isEmpty()) {
            return published.topic();
        }
        // P3-1b：api.@Subscribe
        Subscribe anno = eventClass.getAnnotation(Subscribe.class);
        if (anno != null && !anno.value().isBlank()) {
            return anno.value();
        }
        return null;
    }
}
