package com.orion.event.core.integration;

import com.orion.event.core.receive.EventTopicProvider;

import java.util.Set;

/**
 * 集成事件 Topic 提供者。
 *
 * <p>用于解耦消息队列配置与具体的 Topic 注册实现。
 * 不同模块可以有不同的 Topic 发现机制：
 * <ul>
 *   <li>扫描 {@code IntegrationEvent} 子类</li>
 *   <li>从配置文件读取</li>
 *   <li>动态注册</li>
 * </ul>
 *
 * <p>该接口遵循依赖倒置原则（DIP），允许 Redis、Kafka 等技术模块依赖抽象而非具体实现。
 *
 * <p>P1-9 Step 3 (2/2)：从旧 core topic 提供者接口迁入 orion-event-core。
 * SR-3a 已删除旧位置的兼容壳。</p>
 *
 * @since 1.0
 */
public interface IntegrationEventTopicProvider extends EventTopicProvider {

    /**
     * 获取所有集成事件的 Topic。
     *
     * @return 不可变的 Topic 集合，如果没有 Topic 则返回空集合
     */
    Set<String> getTopics();
}
