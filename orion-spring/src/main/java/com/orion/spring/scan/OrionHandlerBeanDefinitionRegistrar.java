package com.orion.spring.scan;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.core.type.filter.AnnotationTypeFilter;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * P1-2: Orion handler 扫描注册器——替代旧 {@code @Service} 元注解的 Spring 组件发现。
 *
 * <p>主动扫描两套包路径并注册为 Spring Bean：</p>
 * <ul>
 *   <li>新路径：{@code com.orion.api.annotation.CommandHandler} / {@code QueryHandler}</li>
 *   <li>旧路径：{@code com.orion.core.application.annotation.CommandHandler} / {@code QueryHandler}</li>
 * </ul>
 *
 * <p>触发方式：</p>
 * <ul>
 *   <li><b>显式</b>：业务工程标注 {@link EnableOrionHandlers} 注解</li>
 *   <li><b>隐式</b>：{@code orion-spring-boot-starter} 的 AutoConfiguration 直接
 *       {@code @Import(OrionHandlerBeanDefinitionRegistrar.class)}</li>
 * </ul>
 */
public class OrionHandlerBeanDefinitionRegistrar implements ImportBeanDefinitionRegistrar,
        EnvironmentAware, BeanFactoryAware {

    private static final Logger log = LoggerFactory.getLogger(OrionHandlerBeanDefinitionRegistrar.class);

    /** P1-2 起 orion-api 提供的纯业务契约 CommandHandler（无 @Service） */
    private static final Class<com.orion.api.annotation.CommandHandler> NEW_COMMAND_HANDLER =
            com.orion.api.annotation.CommandHandler.class;
    private static final Class<com.orion.api.annotation.QueryHandler> NEW_QUERY_HANDLER =
            com.orion.api.annotation.QueryHandler.class;

    /** 旧路径 CommandHandler（@Deprecated，P1-9 删除） */
    private static final Class<com.orion.core.application.annotation.CommandHandler> OLD_COMMAND_HANDLER =
            com.orion.core.application.annotation.CommandHandler.class;
    private static final Class<com.orion.core.application.annotation.QueryHandler> OLD_QUERY_HANDLER =
            com.orion.core.application.annotation.QueryHandler.class;

    private Environment environment;
    private ListableBeanFactory beanFactory;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void setBeanFactory(BeanFactory beanFactory) throws BeansException {
        if (beanFactory instanceof ListableBeanFactory listable) {
            this.beanFactory = listable;
        }
    }

    @Override
    public void registerBeanDefinitions(AnnotationMetadata importingClassMetadata,
                                        BeanDefinitionRegistry registry) {
        Set<String> basePackages = resolveBasePackages(importingClassMetadata);

        if (basePackages.isEmpty()) {
            log.debug("OrionHandlerBeanDefinitionRegistrar: 未配置扫描包路径，跳过 handler 扫描。"
                    + "请使用 @EnableOrionHandlers(basePackages = \"...\") 或在 starter 中配置。");
            return;
        }

        ClassPathScanningCandidateComponentProvider scanner = createScanner();

        int registered = 0;
        for (String basePackage : basePackages) {
            for (BeanDefinition candidate : scanner.findCandidateComponents(basePackage)) {
                String beanName = candidate instanceof AnnotatedBeanDefinition annotated
                        ? resolveBeanName(annotated)
                        : candidate.getBeanClassName();
                if (beanName == null) {
                    beanName = candidate.getBeanClassName();
                }
                if (beanName != null && !registry.containsBeanDefinition(beanName)) {
                    registry.registerBeanDefinition(beanName, candidate);
                    registered++;
                    log.debug("OrionHandlerBeanDefinitionRegistrar: 注册 handler bean '{}' ({})",
                            beanName, candidate.getBeanClassName());
                }
            }
        }

        log.info("OrionHandlerBeanDefinitionRegistrar: 扫描 {} 个包，注册 {} 个 handler bean",
                basePackages.size(), registered);
    }

    private ClassPathScanningCandidateComponentProvider createScanner() {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false, environment);
        scanner.addIncludeFilter(new AnnotationTypeFilter(NEW_COMMAND_HANDLER, true, true));
        scanner.addIncludeFilter(new AnnotationTypeFilter(NEW_QUERY_HANDLER, true, true));
        scanner.addIncludeFilter(new AnnotationTypeFilter(OLD_COMMAND_HANDLER, true, true));
        scanner.addIncludeFilter(new AnnotationTypeFilter(OLD_QUERY_HANDLER, true, true));
        return scanner;
    }

    private static final String SCAN_PACKAGES_PROPERTY = "orion.handler.scan-packages";

    private Set<String> resolveBasePackages(AnnotationMetadata metadata) {
        Set<String> packages = new HashSet<>();

        // 1. 从 @EnableOrionHandlers 读取显式配置的包路径
        Map<String, Object> attrs = metadata.getAnnotationAttributes(EnableOrionHandlers.class.getName());
        if (attrs != null) {
            String[] configured = (String[]) attrs.get("basePackages");
            if (configured != null) {
                for (String pkg : configured) {
                    if (pkg != null && !pkg.isEmpty()) {
                        packages.add(pkg);
                    }
                }
            }
        }

        // 2. 从 Spring 环境变量读取（orion.handler.scan-packages，逗号分隔）
        if (environment != null) {
            String envPackages = environment.getProperty(SCAN_PACKAGES_PROPERTY);
            if (envPackages != null && !envPackages.isBlank()) {
                for (String pkg : envPackages.split(",")) {
                    String trimmed = pkg.trim();
                    if (!trimmed.isEmpty()) {
                        packages.add(trimmed);
                    }
                }
            }
        }

        // 3. 从 Spring Boot AutoConfigurationPackages 推导业务启动包（starter 隐式导入场景）。
        //    使用反射避免 orion-spring 对 spring-boot-autoconfigure 的硬编译依赖。
        if (packages.isEmpty() && beanFactory != null) {
            List<String> autoPackages = getAutoConfigurationPackages(beanFactory);
            if (autoPackages != null && !autoPackages.isEmpty()) {
                packages.addAll(autoPackages);
                log.debug("OrionHandlerBeanDefinitionRegistrar: 从 AutoConfigurationPackages 推导扫描包 {}",
                        autoPackages);
            }
        }

        return packages;
    }

    /**
     * 通过反射调用 Spring Boot 的 {@code AutoConfigurationPackages.get(beanFactory)}
     * 以推导业务启动包。在 Spring Boot 环境下可用；在纯 Spring 环境下返回 null。
     */
    @SuppressWarnings("unchecked")
    private static List<String> getAutoConfigurationPackages(ListableBeanFactory beanFactory) {
        try {
            Class<?> acpClass = Class.forName(
                    "org.springframework.boot.autoconfigure.AutoConfigurationPackages");
            java.lang.reflect.Method hasMethod = acpClass.getMethod("has", BeanFactory.class);
            java.lang.reflect.Method getMethod = acpClass.getMethod("get", BeanFactory.class);
            if (Boolean.TRUE.equals(hasMethod.invoke(null, beanFactory))) {
                return (List<String>) getMethod.invoke(null, beanFactory);
            }
        } catch (Exception e) {
            log.debug("AutoConfigurationPackages 不可用（非 Spring Boot 环境）: {}", e.toString());
        }
        return null;
    }

    /**
     * 从 AnnotatedBeanDefinition 中提取 bean 名称。
     * 优先使用显式声明的 bean name，其次用类名首字母小写。
     */
    private String resolveBeanName(AnnotatedBeanDefinition definition) {
        Map<String, Object> annotationAttrs =
                definition.getMetadata().getAnnotationAttributes(NEW_COMMAND_HANDLER.getName());
        if (annotationAttrs == null) {
            annotationAttrs = definition.getMetadata()
                    .getAnnotationAttributes(NEW_QUERY_HANDLER.getName());
        }
        if (annotationAttrs == null) {
            annotationAttrs = definition.getMetadata()
                    .getAnnotationAttributes(OLD_COMMAND_HANDLER.getName());
        }
        if (annotationAttrs == null) {
            annotationAttrs = definition.getMetadata()
                    .getAnnotationAttributes(OLD_QUERY_HANDLER.getName());
        }
        if (annotationAttrs != null && annotationAttrs.containsKey("value")) {
            Object value = annotationAttrs.get("value");
            if (value instanceof String s && !s.isEmpty()) {
                return s;
            }
        }
        // fallback: 类名首字母小写
        String className = definition.getBeanClassName();
        if (className != null) {
            int lastDot = className.lastIndexOf('.');
            String simpleName = lastDot >= 0 ? className.substring(lastDot + 1) : className;
            return Character.toLowerCase(simpleName.charAt(0)) + simpleName.substring(1);
        }
        return null;
    }
}
