package com.orion.spring.event.integration;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.event.DomainEvent;
import com.orion.api.event.IntegrationEvent;
import com.orion.event.core.integration.DefaultTopicResolver;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.event.core.receive.EventTopicProvider;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.util.ClassUtils;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Topic 注册表
 *
 * <p>通过扫描 {@link DomainEvent} 实现类注册可跨进程接收的 Topic。
 * 同时实现 {@link EventTopicProvider}（中立 topic 集合）、临时的
 * {@link IntegrationEventTopicProvider} 与
 * {@link IntegrationEventTypeResolver}（topic → 具体类映射），
 * 供 Redis / Kafka 等消息队列模块在消费端做 typed 反序列化使用。
 *
 * <p>SR-3a：仅实现 event-core 的 topic 端口。已退役的 core 兼容接口不再支持注入。</p>
 *
 * <p>支持两种 Topic 发现方式：
 * <ul>
 *   <li>包扫描：扫描指定包路径下的 IntegrationEvent 子类（自动获得 topic→class 映射）</li>
 *   <li>手动配置：直接指定 topic 列表（仅 topic 集合，无 class 映射 —— 消费端将无法 typed dispatch）</li>
 * </ul>
 *
 * <p><b>注意</b>：此类不使用 {@code @Component} 注解，应通过配置类手动创建 Bean。
 * 配置参数通过构造函数注入，而非 {@code @ConfigurationProperties}，以保持模块独立性。
 */
@Slf4j
public class TopicRegistry implements EventTopicProvider,
        IntegrationEventTopicProvider,
        IntegrationEventTypeResolver,
        ApplicationListener<ContextRefreshedEvent> {

    /**
     * P3-1b：decorator 的内层默认 resolver（纯 event-core，仅读 {@code api.@Subscribe}）。
     * 不在构造期注入，避免与 {@link TopicRegistry} 自身 ({@code @ConditionalOnMissingBean}) 形成 bean 循环；
     * event-core 无状态、可单例复用。
     */
    private static final DefaultTopicResolver DEFAULT_API_RESOLVER = new DefaultTopicResolver();

    private final List<String> scanPackages;
    private final Set<String> manualTopics;
    private final ApplicationContext applicationContext;
    private final Set<String> TOPICS = new HashSet<>();
    /** U4 仅为 legacy 解码保留的 topic→Integration 类型映射；U5 随旧解码分支删除。 */
    private final Map<String, Class<? extends IntegrationEvent>> topicToClass = new ConcurrentHashMap<>();

    /**
     * 构造函数 - 接收配置参数
     *
     * @param scanPackages       要扫描的包路径列表
     * @param manualTopics       手动指定的 topic 集合
     * @param applicationContext Spring 应用上下文
     */
    public TopicRegistry(List<String> scanPackages,
                         Set<String> manualTopics,
                         ApplicationContext applicationContext) {
        this.scanPackages = scanPackages != null ? scanPackages : List.of();
        this.manualTopics = manualTopics != null ? manualTopics : Set.of();
        this.applicationContext = applicationContext;
    }

    @PostConstruct
    private void registerTopic() {
        TOPICS.clear();
        topicToClass.clear();

        // 1. 添加手动配置的 topics（无 class 映射）
        if (!manualTopics.isEmpty()) {
            TOPICS.addAll(manualTopics);
            log.info("手动配置的 topics（无 class 映射，消费端将无法 typed dispatch）: {}", manualTopics);
        }

        // 2. 扫描包路径（同时建 topic→class 映射）
        if (!scanPackages.isEmpty()) {
            for (String scanPackage : scanPackages) {
                scanPackageForTopics(scanPackage);
            }
        }

        // 3. 检查结果
        if (TOPICS.isEmpty()) {
            log.warn("未发现任何集成事件 Topic！请检查配置：" +
                    "orion.event.topic-registry.scan-packages 或 " +
                    "orion.event.topic-registry.topics");
        } else {
            log.info("已注册 {} 个集成事件 Topic: {}（含 class 映射 {} 个）",
                    TOPICS.size(), TOPICS, topicToClass.size());
        }
    }

    private void scanPackageForTopics(String scanPackage) {
        // 使用 Spring 的 ClassPathScanningCandidateComponentProvider 扫描类
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(DomainEvent.class));

        Set<BeanDefinition> candidates = scanner.findCandidateComponents(scanPackage);

        for (BeanDefinition candidate : candidates) {
            try {
                String className = candidate.getBeanClassName();
                Class<?> clazz = ClassUtils.forName(className, applicationContext.getClassLoader());

                Published published = clazz.getAnnotation(Published.class);
                if (published != null) {
                    if (published.delivery() == Delivery.LOCAL || StringUtils.isBlank(published.topic())) {
                        continue;
                    }
                    registerDiscoveredTopic(published.topic(), clazz);
                    continue;
                }
                if (!IntegrationEvent.class.isAssignableFrom(clazz)) {
                    continue;
                }

                String topic = extractLegacyTopicFromEventClass(clazz);
                if (StringUtils.isNotBlank(topic)) {
                    registerDiscoveredTopic(topic, clazz);
                }
            } catch (Exception e) {
                log.warn("注册 topic 异常: {}", candidate.getBeanClassName(), e);
            }
        }
    }

    public Set<String> getTopics() {
        return Collections.unmodifiableSet(TOPICS);
    }

    @Override
    public Class<? extends IntegrationEvent> resolveType(String topic) {
        return topic == null ? null : topicToClass.get(topic);
    }

    /**
     * 手动注册 topic → class 映射（供运行期动态扩展使用）。
     *
     * <p>参数和内部映射均使用 {@code Class<? extends api.IntegrationEvent>}；legacy decoder
     * 只依赖 API 契约，不再要求事件继承某个实现基类。</p>
     *
     * @param topic       topic 名称
     * @param eventClass  集成事件类（api 契约类型）
     */
    public void registerTopicClass(String topic, Class<? extends IntegrationEvent> eventClass) {
        if (StringUtils.isBlank(topic) || eventClass == null) {
            return;
        }
        TOPICS.add(topic);
        topicToClass.put(topic, eventClass);
    }

    /**
     * P3-1b review followup + P3-2a 扩展：topic 解析逻辑（发布路径 {@code RedisEventBus} 走 resolver 优先、
     * {@code getTopic()} 兜底，ADR-0003 §2.2 裁决二）。
     *
     * <p>本类<b>不</b>直接 {@code implements com.orion.event.core.integration.TopicResolver}——
     * 否则 starter-core 场景下业务方自定义 {@code TopicResolver} bean 会与本 bean 形成
     * 多候选，{@code ObjectProvider.getIfAvailable()} 抛 {@code NoUniqueBeanDefinitionException}。
     * 改由 {@code CoreEventConfig.topicResolver(TopicRegistry)} 以
     * {@code @ConditionalOnMissingBean(TopicResolver.class)} adapter bean 暴露本方法为
     * {@code TopicResolver}：业务自定义 resolver 存在时 adapter 退让，只有业务 resolver 作为
     * {@code TopicResolver} 候选；本 bean 仍注册（供消费侧 {@code EventTopicProvider} 与临时的
     * {@code IntegrationEventTypeResolver} 注入），但不参与 publish 路径 bean 候选。
     *
     * <p>解析规则（ADR-0003 §2.2 裁决二 + §8 #16，分两支）：
     * <ol>
     *   <li><b>{@code @Published} 事件</b>：topic = {@code @Published.topic} 非空白值；缺失/空白时
     *       <b>不回退</b> {@code @Subscribe}/类名（遵 10 §7.4.2 红线），返回 {@code null} 让调用方
     *       （{@code RedisEventBus}）决定 fail-fast 或回退。</li>
 *   <li><b>非 {@code @Published} 事件</b>：{@code api.@Subscribe}（委托 {@link DefaultTopicResolver}）
 *       → {@code null}（类名兜底交 {@code RedisEventBus} 回退 {@code payload.getTopic()}）。</li>
     * </ol>
     *
     * @param eventClass 集成事件类（api 契约类型）
     * @return topic 名称；未命中返回 {@code null}（调用方回退 {@code getTopic()}）
     */
    public String resolveTopic(Class<? extends IntegrationEvent> eventClass) {
        if (eventClass == null) {
            return null;
        }
        // P3-2a：@Published 事件——topic 只从 @Published.topic 取，不回退 @Subscribe/类名（10 §7.4.2 红线）
        Published published = eventClass.getAnnotation(Published.class);
        if (published != null) {
            return !published.topic().isBlank() ? published.topic() : null;
        }
        // 非 @Published 事件仅委托 API resolver；未命中交由调用方回退 payload.getTopic()。
        return DEFAULT_API_RESOLVER.resolveTopic(eventClass);
    }

    private void registerDiscoveredTopic(String topic, Class<?> eventClass) {
        TOPICS.add(topic);
        if (IntegrationEvent.class.isAssignableFrom(eventClass)) {
            topicToClass.put(topic, eventClass.asSubclass(IntegrationEvent.class));
        }
    }

    private String extractLegacyTopicFromEventClass(Class<?> eventClass) {
        try {
            Object instance = eventClass.getDeclaredConstructor().newInstance();
            if (instance instanceof IntegrationEvent) {
                return ((IntegrationEvent) instance).getTopic();
            }
        } catch (Exception e) {
            throw new RuntimeException("topic获取失败：" + eventClass.getSimpleName(), e);
        }

        return null;
    }

    @Override
    public void onApplicationEvent(ContextRefreshedEvent event) {
        if (event.getApplicationContext().getParent() == null) {
            TOPICS.clear();
            topicToClass.clear();
            registerTopic();
        }
    }

}
