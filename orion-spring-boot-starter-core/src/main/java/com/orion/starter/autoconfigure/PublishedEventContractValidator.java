package com.orion.starter.autoconfigure;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.api.domain.AggregateRoot;
import com.orion.event.core.delivery.LocalFirstDeliveryCapability;
import com.orion.event.core.registry.RegisteredEvent;
import com.orion.event.transport.EventTransport;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * P3-2b 启动期 `@Published` 事件契约校验器。
 *
 * <p>扫描 `@Published` 事件类，校验下列契约规则（10 §7.4.3、ADR-0003 §2.1/§2.3 与 ADR-0008 U2 裁决）：
 * <ol>
 *   <li>`@Published(delivery≠LOCAL)` 必有非空 `topic`（不回退 @Subscribe/类名，10 §7.4.2 红线）。</li>
 *   <li>`@Published(delivery≠LOCAL)` 必带 `@RegisteredEvent`（schemaVersion 锚点，ADR-0003 §2.3 裁决三）。</li>
 *   <li>`@Published(delivery≠LOCAL)` 事件字段类型不得引用聚合/领域内部类型（`AggregateRoot` 子类型 /
 *       JPA `@Entity` / `*.domain..` 包），须为值对象/DTO/JDK 类型（10 §7.4.3 契约稳定性）。</li>
 *   <li>`@Published(DISTRIBUTED)` 必须恰有一个中性 `EventTransport`；legacy integration bus 不计入。</li>
 *   <li>`@Published(LOCAL_FIRST)` 必须由 starter-JPA canonical capability 证明安全拓扑。</li>
 * </ol>
 *
 * <p>违例 fail-fast（启动期抛 {@link IllegalStateException}）。扫描范围：`scan-packages` 非空时用之，
 * **为空时回退 `AutoConfigurationPackages.get(...)`**（应用主包，复刻 {@code OrionHandlerBeanDefinitionRegistrar}
 * 既有用法），使默认 Spring Boot 应用即生效；两者皆缺则启动校验降级 no-op（仅 log info）。
 *
 * <p>**不改 P2-4 `RegisteredEventRegistrar` 默认空=不扫描的注册语义**（校验器扫描范围与注册器解耦）。
 * legacy `IntegrationEvent`（无 `@Published`）走 `getTopic()` 的分布式兼容路径是显式例外
 * （ADR-0003 §2.1 红线），本校验器只校验 `@Published` 事件，不判 legacy 违规。
 *
 * <p>实现 {@link SmartInitializingSingleton}——所有 singleton bean 创建后、context refresh 完成前触发，
 * 确保启动期 fail-fast。
 *
 * @since P3-2b
 */
@Slf4j
public class PublishedEventContractValidator implements SmartInitializingSingleton {

    private final List<String> scanPackages;
    private final ApplicationContext applicationContext;

    public PublishedEventContractValidator(List<String> scanPackages, ApplicationContext applicationContext) {
        this.scanPackages = scanPackages != null ? scanPackages : List.of();
        this.applicationContext = applicationContext;
    }

    @Override
    public void afterSingletonsInstantiated() {
        List<String> packages = resolveScanPackages();
        if (packages.isEmpty()) {
            log.info("PublishedEventContractValidator: scan-packages 为空且 AutoConfigurationPackages 不可用，启动校验降级 no-op");
            return;
        }

        List<Class<?>> publishedEvents = scanForPublishedEvents(packages);
        if (publishedEvents.isEmpty()) {
            log.debug("PublishedEventContractValidator: 未发现 @Published 事件（扫描包 {}）", packages);
            return;
        }

        List<String> violations = new ArrayList<>();
        List<String> neutralBrokerBeanNames = new ArrayList<>(
                applicationContext.getBeansOfType(EventTransport.class).keySet());
        LocalFirstDeliveryCapability localFirstCapability = resolveLocalFirstCapability();
        for (Class<?> eventClass : publishedEvents) {
            validateContract(eventClass, neutralBrokerBeanNames, localFirstCapability, violations);
        }

        if (!violations.isEmpty()) {
            throw new IllegalStateException(
                    "@Published 事件契约校验失败（" + violations.size() + " 项违例）:\n"
                            + String.join("\n", violations)
                            + "\n——10 §7.4.3、ADR-0003 §2.1/§2.3 与 ADR-0008 U2 裁决，修复后重启");
        }

        log.info("PublishedEventContractValidator: 校验通过 {} 个 @Published 事件（扫描包 {}）", publishedEvents.size(), packages);
    }

    private List<String> resolveScanPackages() {
        if (!scanPackages.isEmpty()) {
            return scanPackages;
        }
        // 回退 AutoConfigurationPackages（复刻 OrionHandlerBeanDefinitionRegistrar 既有用法）
        if (applicationContext instanceof ConfigurableApplicationContext cac) {
            ConfigurableListableBeanFactory bf = cac.getBeanFactory();
            List<String> autoPackages = getAutoConfigurationPackages(bf);
            if (autoPackages != null && !autoPackages.isEmpty()) {
                log.debug("PublishedEventContractValidator: 从 AutoConfigurationPackages 推导扫描包 {}", autoPackages);
                return autoPackages;
            }
        }
        return List.of();
    }

    @SuppressWarnings("unchecked")
    private static List<String> getAutoConfigurationPackages(ConfigurableListableBeanFactory beanFactory) {
        try {
            Class<?> acpClass = Class.forName("org.springframework.boot.autoconfigure.AutoConfigurationPackages");
            java.lang.reflect.Method hasMethod = acpClass.getMethod("has", org.springframework.beans.factory.BeanFactory.class);
            java.lang.reflect.Method getMethod = acpClass.getMethod("get", org.springframework.beans.factory.BeanFactory.class);
            if (Boolean.TRUE.equals(hasMethod.invoke(null, beanFactory))) {
                return (List<String>) getMethod.invoke(null, beanFactory);
            }
        } catch (Exception e) {
            log.debug("AutoConfigurationPackages 不可用（非 Spring Boot 环境）: {}", e.toString());
        }
        return null;
    }

    private List<Class<?>> scanForPublishedEvents(List<String> packages) {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Published.class));

        List<Class<?>> result = new ArrayList<>();
        for (String pkg : packages) {
            Set<BeanDefinition> candidates = scanner.findCandidateComponents(pkg);
            for (BeanDefinition candidate : candidates) {
                try {
                    String className = candidate.getBeanClassName();
                    result.add(ClassUtils.forName(className, applicationContext.getClassLoader()));
                } catch (Exception e) {
                    log.warn("PublishedEventContractValidator: 加载类失败 {}", candidate.getBeanClassName(), e);
                }
            }
        }
        return result;
    }

    private void validateContract(
            Class<?> eventClass,
            List<String> neutralBrokerBeanNames,
            LocalFirstDeliveryCapability localFirstCapability,
            List<String> violations) {
        Published published = eventClass.getAnnotation(Published.class);
        if (published == null) {
            return;
        }
        // LOCAL 事件不受校验约束（窗口期零配置体验不破坏，验收④）
        if (published.delivery() == Delivery.LOCAL) {
            return;
        }

        String className = eventClass.getName();

        validateDeliveryGate(
                className,
                published.delivery(),
                neutralBrokerBeanNames,
                localFirstCapability,
                violations);

        // 规则②：必带 @RegisteredEvent
        if (!eventClass.isAnnotationPresent(RegisteredEvent.class)) {
            violations.add(className + ": @Published(delivery=" + published.delivery()
                    + ") 缺 @RegisteredEvent（schemaVersion 锚点，ADR-0003 §2.3）");
        }

        // 规则①：必有非空 topic
        if (published.topic().isBlank()) {
            violations.add(className + ": @Published(delivery=" + published.delivery()
                    + ") 缺 topic（跨进程必显式 @Published.topic，10 §7.4.2 红线）");
        }

        // 规则③：字段类型不得引用聚合/领域内部类型
        for (Field field : eventClass.getDeclaredFields()) {
            Class<?> fieldType = field.getType();
            if (isDomainInternal(fieldType)) {
                violations.add(className + "." + field.getName() + ": 字段类型 "
                        + fieldType.getName() + " 引用聚合/领域内部类型（10 §7.4.3 契约稳定性）");
            }
        }
    }

    private static void validateDeliveryGate(
            String className,
            Delivery delivery,
            List<String> neutralBrokerBeanNames,
            LocalFirstDeliveryCapability localFirstCapability,
            List<String> violations) {
        if (delivery == Delivery.LOCAL_FIRST) {
            if (neutralBrokerBeanNames.size() != 1) {
                violations.add(className + ": @Published(delivery=LOCAL_FIRST) requires exactly one "
                        + "EventTransport, found " + neutralBrokerBeanNames.size()
                        + " (beans=" + neutralBrokerBeanNames + ")");
            }
            if (!localFirstCapability.enabled()) {
                violations.add(className + ": @Published(delivery=LOCAL_FIRST) requires an enabled "
                        + "canonical capability: " + localFirstCapability.disabledReason());
            }
            return;
        }
        if (delivery == Delivery.DISTRIBUTED && neutralBrokerBeanNames.size() != 1) {
            violations.add(className + ": @Published(delivery=DISTRIBUTED) requires exactly one "
                    + "EventTransport, found " + neutralBrokerBeanNames.size()
                    + " (beans=" + neutralBrokerBeanNames + ")");
        }
    }

    private LocalFirstDeliveryCapability resolveLocalFirstCapability() {
        if (!applicationContext.containsBean(LocalFirstDeliveryCapability.CANONICAL_BEAN_NAME)) {
            return LocalFirstDeliveryCapability.disabled(
                    "canonical LOCAL_FIRST capability bean is unavailable");
        }
        Object candidate = applicationContext.getBean(LocalFirstDeliveryCapability.CANONICAL_BEAN_NAME);
        if (!(candidate instanceof LocalFirstDeliveryCapability capability)) {
            return LocalFirstDeliveryCapability.disabled(
                    "canonical LOCAL_FIRST capability bean has an invalid type");
        }
        return capability;
    }

    private boolean isDomainInternal(Class<?> type) {
        // 规则（10 §7.4.3 契约稳定性）：字段类型不是 AggregateRoot 子类型 /
        // 不在 *.domain.. 包（含 domain 根包 + 子包）/ 不是 JPA 实体
        if (AggregateRoot.class.isAssignableFrom(type)) {
            return true;
        }
        // JPA @Entity 注解——按名检查避免 starter-core 硬依赖 jakarta.persistence
        if (hasJpaEntityAnnotation(type)) {
            return true;
        }
        Package pkg = type.getPackage();
        if (pkg == null) {
            return false;
        }
        String pkgName = pkg.getName();
        // 覆盖 *.domain.. （domain 根包 + 子包）：endsWith(".domain") 命中 com.foo.domain，
        // contains(".domain.") 命中 com.foo.domain.event / com.foo.domain.sub
        return pkgName.endsWith(".domain") || pkgName.contains(".domain.");
    }

    private static boolean hasJpaEntityAnnotation(Class<?> type) {
        for (java.lang.annotation.Annotation anno : type.getAnnotations()) {
            if (anno.annotationType().getName().equals("jakarta.persistence.Entity")) {
                return true;
            }
        }
        return false;
    }
}
