package com.orion.spring.event.integration;

import com.orion.api.annotation.Published;
import com.orion.api.event.IntegrationEvent;
import com.orion.event.core.integration.DefaultTopicResolver;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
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
 * <p>通过扫描 IntegrationEvent 子类自动注册集成事件的 Topic。
 * 同时实现 {@link IntegrationEventTopicProvider}（topic 集合）与
 * {@link IntegrationEventTypeResolver}（topic → 具体类映射），
 * 供 Redis / Kafka 等消息队列模块在消费端做 typed 反序列化使用。
 *
 * <p>P1-9 Step 4B：同时实现新旧接口以保证 Spring 运行期注入兼容。
 * 旧 {@code core.event.integration.*} extends 新 {@code event.core.integration.*}，
 * 方法签名一致；实现接口冗余但不可或缺——仅实现新接口时，旧类型 {@code @Autowired} 拿不到 bean。
 * 下一大版本删除旧接口时同步移除本 implements 子句。</p>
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
public class TopicRegistry implements IntegrationEventTopicProvider,
        IntegrationEventTypeResolver,
        com.orion.core.event.integration.IntegrationEventTopicProvider,
        com.orion.core.event.integration.IntegrationEventTypeResolver,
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
    /**
     * Topic→class 映射。泛型绑定用 {@code core.IntegrationEvent}（old extends new 的子类型），
     * 以同时满足新旧两版 {@code IntegrationEventTypeResolver.resolveType()} 返回类型：
     * 新版返回 {@code Class<? extends api.IntegrationEvent>}，旧版返回 {@code Class<? extends core.IntegrationEvent>}。
     * 由于 {@code core.IntegrationEvent extends api.IntegrationEvent}，{@code Class<? extends core.IntegrationEvent>}
     * 是 {@code Class<? extends api.IntegrationEvent>} 的合法协变。
     */
    private final Map<String, Class<? extends com.orion.core.event.integration.IntegrationEvent>> topicToClass = new ConcurrentHashMap<>();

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

    @SuppressWarnings("unchecked")
    private void scanPackageForTopics(String scanPackage) {
        // 使用 Spring 的 ClassPathScanningCandidateComponentProvider 扫描类
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(IntegrationEvent.class));

        Set<BeanDefinition> candidates = scanner.findCandidateComponents(scanPackage);

        for (BeanDefinition candidate : candidates) {
            try {
                String className = candidate.getBeanClassName();
                Class<?> clazz = ClassUtils.forName(className, applicationContext.getClassLoader());

                String topic = extractTopicFromEventClass(clazz);
                if (StringUtils.isNotBlank(topic)) {
                    TOPICS.add(topic);
                    if (com.orion.core.event.integration.IntegrationEvent.class.isAssignableFrom(clazz)) {
                        // core.IntegrationEvent 子类可存入 topicToClass（满足新旧 resolveType 返回类型约束）
                        topicToClass.put(topic, (Class<? extends com.orion.core.event.integration.IntegrationEvent>) clazz);
                    }
                    // P2+ 兜底：纯 api.IntegrationEvent 实现类（不继承 core 抽象类）仅注册 topic，
                    // 无法写入 topicToClass（运行期实例确实满足 api 契约，但 resolveType 返回 null）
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
    public Class<? extends com.orion.core.event.integration.IntegrationEvent> resolveType(String topic) {
        return topic == null ? null : topicToClass.get(topic);
    }

    /**
     * 手动注册 topic → class 映射（供运行期动态扩展使用）。
     *
     * <p>参数类型为 {@code Class<? extends api.IntegrationEvent>}（新 API 契约），
     * 而非 {@code Class<? extends core.IntegrationEvent>}——公开方法不应收窄到兼容壳类型。
     * 内部判断：如果传入的 class 同时是 {@code core.IntegrationEvent} 子类，
     * 则写入 topicToClass 映射（满足 typed dispatch）；否则仅注册 topic
     * （与扫描逻辑的 fallback 一致）。</p>
     *
     * @param topic       topic 名称
     * @param eventClass  集成事件类（api 契约类型）
     */
    @SuppressWarnings("unchecked")
    public void registerTopicClass(String topic, Class<? extends IntegrationEvent> eventClass) {
        if (StringUtils.isBlank(topic) || eventClass == null) {
            return;
        }
        TOPICS.add(topic);
        if (com.orion.core.event.integration.IntegrationEvent.class.isAssignableFrom(eventClass)) {
            topicToClass.put(topic, (Class<? extends com.orion.core.event.integration.IntegrationEvent>) eventClass);
        }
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
     * {@code TopicResolver} 候选；本 bean 仍注册（供消费侧 {@code IntegrationEventTopicProvider} /
     * {@code IntegrationEventTypeResolver} 注入），但不参与 publish 路径 bean 候选。
     *
     * <p>解析规则（ADR-0003 §2.2 裁决二 + §8 #16，分两支）：
     * <ol>
     *   <li><b>{@code @Published} 事件</b>：topic = {@code @Published.topic} 非空白值；缺失/空白时
     *       <b>不回退</b> {@code @Subscribe}/类名（遵 10 §7.4.2 红线），返回 {@code null} 让调用方
     *       （{@code RedisEventBus}）决定 fail-fast 或回退。</li>
     *   <li><b>legacy 非 {@code @Published} 事件</b>：{@code api.@Subscribe}（委托 {@link DefaultTopicResolver}）
     *       → legacy {@code core.application.annotation.@Subscribe}（本类补，依赖 {@code orion-core}，spring 模块允许）
     *       → {@code null}（类名兜底交 {@code RedisEventBus} 回退 {@code payload.getTopic()}，
     *       由 {@code core.IntegrationEvent} 负责类名推断；类名最内层、绝不先于 legacy，§8 #16②）。</li>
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
        // P3-1b：legacy 非 @Published 事件——api.@Subscribe（委托 DefaultTopicResolver）
        String fromApi = DEFAULT_API_RESOLVER.resolveTopic(eventClass);
        if (StringUtils.isNotBlank(fromApi)) {
            return fromApi;
        }
        // legacy core.@Subscribe（spring 模块允许依赖 core 注解）
        com.orion.core.application.annotation.Subscribe legacy =
                eventClass.getAnnotation(com.orion.core.application.annotation.Subscribe.class);
        if (legacy != null && StringUtils.isNotBlank(legacy.value())) {
            return legacy.value();
        }
        return null;
    }

    private String extractTopicFromEventClass(Class<?> eventClass) {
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