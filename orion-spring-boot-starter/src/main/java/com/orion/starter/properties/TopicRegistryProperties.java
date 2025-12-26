package com.orion.starter.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Topic 注册表配置属性
 *
 * <p>用于配置集成事件 Topic 的发现机制，支持两种方式：
 * <ul>
 *   <li>包扫描：自动扫描指定包下的 IntegrationEvent 子类</li>
 *   <li>手动配置：直接指定 topic 名称列表</li>
 * </ul>
 *
 * <p>配置示例：
 * <pre>
 * orion:
 *   event:
 *     topic-registry:
 *       # 扫描包路径（支持多个）
 *       scan-packages:
 *         - com.example.app.integration
 *         - com.example.app.events
 *       # 手动指定 topics（可选）
 *       topics:
 *         - user.created
 *         - order.completed
 *       # 是否启用扫描（默认 true）
 *       scan-enabled: true
 * </pre>
 *
 * @since 1.0
 */
@Data
@ConfigurationProperties("orion.event.topic-registry")
public class TopicRegistryProperties {

    /**
     * 包扫描路径列表
     *
     * <p>框架将扫描这些包下所有 {@code IntegrationEvent} 子类，
     * 并调用其 {@code getTopic()} 方法获取 topic 名称。
     *
     * <p>支持多个包路径，扫描结果会自动合并去重。
     *
     * <p>默认值：空列表（不扫描任何包）
     */
    private List<String> scanPackages = new ArrayList<>();

    /**
     * 手动指定的 topic 列表
     *
     * <p>如果明确知道需要消费的 topics，可直接配置，无需类扫描。
     * 适用于生产环境优化性能的场景。
     *
     * <p>手动配置的 topics 会与扫描结果合并。
     *
     * <p>默认值：空集合
     */
    private Set<String> topics = new HashSet<>();

    /**
     * 是否启用包扫描
     *
     * <p>设置为 {@code false} 可完全禁用类扫描，仅使用手动配置的 topics。
     * 适用于生产环境提升启动速度。
     *
     * <p>默认值：{@code true}
     */
    private boolean scanEnabled = true;
}
