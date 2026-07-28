package com.orion.event.core.integration;

import com.orion.api.event.IntegrationEvent;

/**
 * 集成事件 topic 解析器（Class → topic）。
 *
 * <p>把 topic 推断从 {@code com.orion.core.event.integration.IntegrationEvent} 构造函数迁出为独立解析策略
 * （[ADR-0003](../../../../../doc/project-refactor-plan/adr/0003-event-metadata-window.md) §2.2 裁决二）。
 * 发布路径（{@code RedisEventBus}）与 metadata header 取自同一 {@code TopicResolver}，避免 resolver 成死代码。
 *
 * <p>P3-1b 默认实现读取 {@code api.annotation.Subscribe}；调用方在未命中时可回退
 * {@code getTopic()}，由保留的 {@code core.IntegrationEvent} 负责类名推断。
 * P3-2a 扩展把 {@code @Published.topic} 接为最高优先级（经同一 {@code TopicResolver} 参与 Redis stream
 * topic 决策、非仅 metadata header）。
 *
 * <p>模块边界（§8 #13）：接口 + 纯 Java 默认实现落 {@code orion-event-core}，仅依赖 {@code orion-api} + slf4j + lombok
 * （过 event-core enforcer）。不复用 {@code TopicRegistry}（在 {@code orion-spring}、含 {@code ApplicationListener} +
 * 旧 core 兼容接口，event-core 引它即越界）。
 *
 * @since P3-1b
 */
public interface TopicResolver {

    /**
     * 解析集成事件的 topic。
     *
     * <p>解析优先级链（ADR-0003 §2.2 裁决二 + §8 #16）：
 * {@code @Published.topic}（P3-2a 最高）→ {@code api.@Subscribe} → {@code getTopic()}
 * （由调用方 fallback，核心事件基类在未标注时按类名推断）。
     *
     * @param eventClass 集成事件类（api 契约类型）
     * @return topic 名称；解析失败返回 {@code null}（调用方回退 {@code getTopic()} 或 fail-fast）
     */
    String resolveTopic(Class<? extends IntegrationEvent> eventClass);
}
