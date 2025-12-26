package com.orion.infrastructure.event.integration;

import com.orion.core.event.IntegrationEvent;
import com.orion.core.event.integration.IntegrationEventTopicProvider;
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
import java.util.Set;

/**
 * Topic 注册表
 *
 * <p>通过扫描 IntegrationEvent 子类自动注册集成事件的 Topic。
 * 实现 {@link IntegrationEventTopicProvider} 接口，供消息队列模块使用。
 *
 * <p>支持两种 Topic 发现方式：
 * <ul>
 *   <li>包扫描：扫描指定包路径下的 IntegrationEvent 子类</li>
 *   <li>手动配置：直接指定 topic 列表</li>
 * </ul>
 *
 * <p><b>注意</b>：此类不使用 {@code @Component} 注解，应通过配置类手动创建 Bean。
 * 配置参数通过构造函数注入，而非 {@code @ConfigurationProperties}，以保持模块独立性。
 */
@Slf4j
public class TopicRegistry implements IntegrationEventTopicProvider, ApplicationListener<ContextRefreshedEvent> {

    private final List<String> scanPackages;
    private final Set<String> manualTopics;
    private final boolean scanEnabled;
    private final ApplicationContext applicationContext;
    private final Set<String> TOPICS = new HashSet<>();

    /**
     * 构造函数 - 接收配置参数
     *
     * @param scanPackages   要扫描的包路径列表
     * @param manualTopics   手动指定的 topic 集合
     * @param scanEnabled    是否启用包扫描
     * @param applicationContext Spring 应用上下文
     */
    public TopicRegistry(List<String> scanPackages,
                        Set<String> manualTopics,
                        boolean scanEnabled,
                        ApplicationContext applicationContext) {
        this.scanPackages = scanPackages != null ? scanPackages : List.of();
        this.manualTopics = manualTopics != null ? manualTopics : Set.of();
        this.scanEnabled = scanEnabled;
        this.applicationContext = applicationContext;
    }

    @PostConstruct
    private void registerTopic() {
        TOPICS.clear();

        // 1. 添加手动配置的 topics
        if (!manualTopics.isEmpty()) {
            TOPICS.addAll(manualTopics);
            log.info("手动配置的 topics: {}", manualTopics);
        }

        // 2. 扫描包路径
        if (scanEnabled && !scanPackages.isEmpty()) {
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
            log.info("已注册 {} 个集成事件 Topic: {}", TOPICS.size(), TOPICS);
        }
    }

    private void scanPackageForTopics(String scanPackage) {
        // 使用 Spring 的 ClassPathScanningCandidateComponentProvider 扫描类
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(IntegrationEvent.class));

        Set<BeanDefinition> candidates = scanner.findCandidateComponents(scanPackage);

        for (BeanDefinition candidate : candidates) {
            try {
                String className = candidate.getBeanClassName();
                Class<?> clazz = ClassUtils.forName(className, applicationContext.getClassLoader());

                if (IntegrationEvent.class.isAssignableFrom(clazz)) {
                    String topic = extractTopicFromEventClass(clazz);
                    if (StringUtils.isNotBlank(topic)) {
                        TOPICS.add(topic);
                    }
                }
            } catch (Exception e) {
                log.warn("注册 topic 异常: {}", candidate.getBeanClassName(), e);
            }
        }
    }

    public Set<String> getTopics() {
        return Collections.unmodifiableSet(TOPICS);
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
            registerTopic();
        }
    }

}
