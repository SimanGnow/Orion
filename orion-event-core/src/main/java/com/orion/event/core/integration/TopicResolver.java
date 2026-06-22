package com.orion.event.core.integration;

import com.orion.api.event.IntegrationEvent;

/**
 * 集成事件 topic 解析器（Class → topic）。
 *
 * <p>把 topic 推断从 {@code com.orion.core.event.integration.IntegrationEvent} 构造函数迁出为独立解析策略
 * （[ADR-0003](../../../../../doc/project-refactor-plan/adr/0003-event-metadata-window.md) §2.2 裁决二）。
 * 发布路径（{@code RedisEventBus}）与 metadata header 取自同一 {@code TopicResolver}，避免 resolver 成死代码。
 *
 * <p>P3-1b 默认实现只读 {@code api.annotation.Subscribe} + {@code getTopic()} fallback
 * （legacy {@code core.application.annotation.Subscribe} → 类名，类名最内层、绝不先于 legacy，§8 #16②）。
 * {@code @Published.topic} 最高优先级由 P3-2a 扩展本接口接入（不在 P3-1b，避免反向编译依赖未存在注解）。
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
     * <p>解析优先级链（§8 #16②，legacy 非 {@code @Published} 事件）：
     * {@code api.@Subscribe} → {@code getTopic()}（其内部 legacy {@code core.@Subscribe} → 类名，类名最内层）。
     * {@code @Published.topic} 最高优先级由 P3-2a 接入，P3-1b 不处理。
     *
     * @param eventClass 集成事件类（api 契约类型）
     * @return topic 名称；解析失败返回 {@code null}（调用方回退 {@code getTopic()} 或 fail-fast）
     */
    String resolveTopic(Class<? extends IntegrationEvent> eventClass);
}
