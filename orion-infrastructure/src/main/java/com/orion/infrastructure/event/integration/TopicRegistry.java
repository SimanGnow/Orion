package com.orion.infrastructure.event.integration;

import com.orion.core.event.IntegrationEvent;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

@Slf4j
@Component
public class TopicRegistry implements ApplicationListener<ContextRefreshedEvent> {
    private static final String SCAN_PATH = "com.siman.aurora.application.integration";

    @Resource
    private ApplicationContext applicationContext;

    private final Set<String> TOPICS = new HashSet<>();

    @PostConstruct
    private void registerTopic() {
        // 使用 Spring 的 ClassPathScanningCandidateComponentProvider 扫描类
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(IntegrationEvent.class));

        Set<BeanDefinition> candidates = scanner.findCandidateComponents(SCAN_PATH);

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
