package com.orion.spring.event.receive;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.event.core.receive.EventTopicProvider;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 扫描 {@link Published} 事件声明的 canonical broker topic。 */
public final class EventTopicRegistry implements EventTopicProvider {
    private final List<String> scanPackages;
    private final Set<String> manualTopics;
    private final ApplicationContext applicationContext;
    private final Set<String> topics = new HashSet<>();

    public EventTopicRegistry(List<String> scanPackages, Set<String> manualTopics, ApplicationContext applicationContext) {
        this.scanPackages = scanPackages == null ? List.of() : scanPackages;
        this.manualTopics = manualTopics == null ? Set.of() : manualTopics;
        this.applicationContext = applicationContext;
    }

    @PostConstruct
    void registerTopics() {
        topics.clear();
        topics.addAll(manualTopics);
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Published.class));
        for (String scanPackage : scanPackages) {
            for (BeanDefinition candidate : scanner.findCandidateComponents(scanPackage)) {
                try {
                    Class<?> type = ClassUtils.forName(candidate.getBeanClassName(), applicationContext.getClassLoader());
                    Published published = type.getAnnotation(Published.class);
                    if (published != null && published.delivery() != Delivery.LOCAL && !published.topic().isBlank()) {
                        topics.add(published.topic());
                    }
                } catch (ClassNotFoundException ignored) {
                    // 忽略无效的扫描候选；契约校验会报告缺失的声明。
                }
            }
        }
    }

    @Override
    public Set<String> getTopics() {
        return Collections.unmodifiableSet(topics);
    }
}
