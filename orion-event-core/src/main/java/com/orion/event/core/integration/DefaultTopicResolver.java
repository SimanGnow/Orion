package com.orion.event.core.integration;

import com.orion.api.annotation.Published;
import com.orion.api.annotation.Subscribe;
import com.orion.api.event.IntegrationEvent;

/**
 * {@link TopicResolver} 的纯 Java 默认实现（P3-1b + P3-2a 扩展）。
 *
 * <p>解析规则（ADR-0003 §2.2 裁决二 + §8 #16，分两支）：
 * <ol>
 *   <li><b>{@code @Published} 事件</b>：topic = {@link Published#topic()} 非空白值；缺失/空白时
 *       <b>不回退</b> {@code @Subscribe}/类名（遵 10 §7.4.2「跨进程必显式 topic」红线），返回 {@code null}
 *       让调用方（{@code RedisEventBus}）决定 fail-fast 或回退。{@code delivery=LOCAL} 时 topic 不需要，
 *       返回 {@code null} 合法；{@code delivery≠LOCAL} 时 {@code RedisEventBus} 不回退 {@code getTopic()}
 *       而是抛异常（运行期 fail-fast，P3-2b 补启动扫描兜底）。</li>
 *   <li><b>legacy 非 {@code @Published} 事件</b>：{@link Subscribe}（{@code api.annotation.Subscribe}）
 *       命中非空白 {@code value()} 即返回（{@code isBlank()} 语义，与旧 {@code core.IntegrationEvent#resolveCustomTopic()}
 *       的 {@code StringUtils.isNotBlank()} 等价）。未命中返回 {@code null}，由调用方回退 {@code payload.getTopic()}
 *       （{@code core.IntegrationEvent.getTopic()} 内部含完整 legacy 链 + 类名兜底）。</li>
 * </ol>
 *
 * <p>不读 legacy {@code com.orion.core.application.annotation.Subscribe}（event-core enforcer 不允许依赖 core 注解）、
 * 不做类名兜底（类名推断依赖 guava {@code CaseFormat} + commons-lang3，event-core enforcer 不允许）。
 *
 * <p>standalone redis 场景（无 starter-core 装饰 resolver）下，{@code ObjectProvider<TopicResolver>} 取不到 bean 时
 * {@code RedisEventBus} 惰性 {@code new DefaultTopicResolver()} 作为对象级兜底。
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
        // P3-2a：@Published 事件——topic 只从 @Published.topic 取，不回退 @Subscribe/类名（10 §7.4.2 红线）
        Published published = eventClass.getAnnotation(Published.class);
        if (published != null) {
            return !published.topic().isBlank() ? published.topic() : null;
        }
        // P3-1b：legacy 非 @Published 事件——api.@Subscribe
        Subscribe anno = eventClass.getAnnotation(Subscribe.class);
        if (anno != null && !anno.value().isBlank()) {
            return anno.value();
        }
        return null;
    }
}
