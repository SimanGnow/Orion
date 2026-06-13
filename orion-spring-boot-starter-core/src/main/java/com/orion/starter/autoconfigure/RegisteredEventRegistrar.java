package com.orion.starter.autoconfigure;

import com.orion.event.core.registry.EventTypeRegistry;
import com.orion.event.core.registry.RegisteredEvent;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;

import java.util.List;

/**
 * 扫描 {@link RegisteredEvent} 标注的事件类并注册到 {@link EventTypeRegistry}（P2-4 Spring 装配侧）。
 *
 * <p>{@code event-core} 保持纯 Java、零 Spring；本扫描器是 Spring 适配，置于 starter-core 的
 * {@code autoconfigure} 包（与边界守卫 allow-list 对齐）。{@code orion.event.scan-packages} 为空时
 * 跳过扫描——业务可改在 {@code @Configuration} 手工 {@link EventTypeRegistry#register} 注册。
 * 仿 {@code TopicRegistry} 的包扫描范式（{@link ClassPathScanningCandidateComponentProvider}
 * + {@link AnnotationTypeFilter}）。</p>
 */
@Slf4j
public class RegisteredEventRegistrar {

    private final EventTypeRegistry registry;
    private final List<String> scanPackages;
    private final ApplicationContext applicationContext;

    public RegisteredEventRegistrar(EventTypeRegistry registry,
                                    List<String> scanPackages,
                                    ApplicationContext applicationContext) {
        this.registry = registry;
        this.scanPackages = scanPackages != null ? scanPackages : List.of();
        this.applicationContext = applicationContext;
    }

    @PostConstruct
    public void scanAndRegister() {
        if (scanPackages.isEmpty()) {
            log.debug("orion.event.scan-packages 为空，跳过 @RegisteredEvent 扫描（业务可手工 register）");
            return;
        }

        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RegisteredEvent.class));

        int count = 0;
        for (String pkg : scanPackages) {
            for (BeanDefinition candidate : scanner.findCandidateComponents(pkg)) {
                try {
                    Class<?> clazz = ClassUtils.forName(
                            candidate.getBeanClassName(), applicationContext.getClassLoader());
                    RegisteredEvent meta = clazz.getAnnotation(RegisteredEvent.class);
                    if (meta != null) {
                        registry.register(meta.type(), meta.version(), clazz);
                        count++;
                    }
                } catch (Exception e) {
                    log.warn("注册 @RegisteredEvent 事件类失败: {}", candidate.getBeanClassName(), e);
                }
            }
        }
        log.info("EventTypeRegistry 扫描注册完成：{} 个事件类（scan-packages={}）", count, scanPackages);
    }
}
