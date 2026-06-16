package com.orion.event.core.registry;

import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link EventTypeRegistry} 的纯 Java 默认实现（线程安全，零 Spring 依赖）。
 *
 * <p>映射结构：{@code eventType -> (version -> Class)}。{@link #resolve} 优先命中已注册映射；
 * 未注册时把 {@code eventType} 当作 FQCN，经 {@code allowed-packages} 白名单校验后反射加载。
 * 白名单为空时放行所有 FQCN（兼容 P2-4 之前直接 {@code Class.forName} 的历史行为）。</p>
 *
 * <p>白名单仅作用于 FQCN 回退路径；显式 {@link #register} 进来的 {@code Class} 由业务代码提供，天然可信，不校验。</p>
 */
@Slf4j
public class DefaultEventTypeRegistry implements EventTypeRegistry {

    /** eventType -> (version -> javaType) */
    private final Map<String, Map<Integer, Class<?>>> typeIndex = new ConcurrentHashMap<>();

    /** 反序列化 FQCN 回退时允许加载的包前缀；空 = 放行所有（兼容历史）。 */
    private final List<String> allowedPackages;

    /** 事件升级器工厂（P2-5）；{@link #findUpgrader} 委托之。无升级器时为空工厂，返回空 Optional。 */
    private final EventUpgraderFactory upgraderFactory;

    public DefaultEventTypeRegistry() {
        this(List.of());
    }

    public DefaultEventTypeRegistry(List<String> allowedPackages) {
        this(allowedPackages, new EventUpgraderFactory());
    }

    public DefaultEventTypeRegistry(List<String> allowedPackages, EventUpgraderFactory upgraderFactory) {
        this.allowedPackages = allowedPackages == null ? List.of() : List.copyOf(allowedPackages);
        this.upgraderFactory = upgraderFactory == null ? new EventUpgraderFactory() : upgraderFactory;
    }

    @Override
    public void register(String eventType, int version, Class<?> javaType) {
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("eventType 不能为空");
        }
        if (javaType == null) {
            throw new IllegalArgumentException("javaType 不能为空: " + eventType + " v" + version);
        }
        Class<?> prev = typeIndex
                .computeIfAbsent(eventType, k -> new ConcurrentHashMap<>())
                .put(version, javaType);
        if (prev != null && prev != javaType) {
            log.warn("事件类型映射被覆盖 eventType={} version={} {} -> {}",
                    eventType, version, prev.getName(), javaType.getName());
        } else {
            log.debug("注册事件类型 eventType={} version={} -> {}", eventType, version, javaType.getName());
        }
    }

    @Override
    public Class<?> resolve(String eventType, int version) {
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("eventType 不能为空");
        }
        Map<Integer, Class<?>> versions = typeIndex.get(eventType);
        if (versions != null) {
            Class<?> javaType = versions.get(version);
            if (javaType != null) {
                return javaType;
            }
            throw new IllegalArgumentException(
                    "事件类型已注册但版本未知: eventType=" + eventType + " version=" + version);
        }
        // 未注册：把 eventType 当作 FQCN 回退加载（受白名单约束）
        return resolveByClassName(eventType);
    }

    private Class<?> resolveByClassName(String className) {
        if (!isAllowed(className)) {
            throw new IllegalArgumentException(
                    "事件类不在 allowed-packages 白名单内，拒绝加载: " + className);
        }
        try {
            return Class.forName(className);
        } catch (ClassNotFoundException e) {
            throw new IllegalArgumentException("无法解析事件类型（类不存在）: " + className, e);
        }
    }

    private boolean isAllowed(String className) {
        if (allowedPackages.isEmpty()) {
            return true;
        }
        for (String prefix : allowedPackages) {
            // 精确包前缀匹配：等于该类/正好处于该包或其子包之下，避免 com.acme.event 误放行 com.acme.eventevil
            if (className.equals(prefix) || className.startsWith(prefix + ".")) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Optional<EventUpgrader> findUpgrader(String eventType, int fromVersion, int toVersion) {
        // P2-5：委托升级器工厂串链；无适用升级器返回空（调用方原样使用旧 JSON）。
        return upgraderFactory.findUpgrader(eventType, fromVersion, toVersion);
    }

    @Override
    public Optional<Integer> latestVersion(String eventType) {
        // P2-10：已注册逻辑类型的最大 schema 版本（upgrade-on-read 目标版本）；未注册返回空。
        Map<Integer, Class<?>> versions = typeIndex.get(eventType);
        if (versions == null || versions.isEmpty()) {
            return Optional.empty();
        }
        return versions.keySet().stream().max(Integer::compareTo);
    }
}
