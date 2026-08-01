package com.orion.event.core.domain;

import java.lang.annotation.Annotation;

/**
 * 顺序解析工具——不编译依赖 Spring，仅在 classpath 存在时反射读取 {@code @Order}。
 */
final class OrderResolver {

    private OrderResolver() {
    }

    static int getOrder(Object candidate, int defaultOrder) {
        try {
            Class<?> orderedClass = Class.forName("org.springframework.core.Ordered");
            if (orderedClass.isInstance(candidate)) {
                return (int) orderedClass.getMethod("getOrder").invoke(candidate);
            }
        } catch (ReflectiveOperationException ignored) {
            // Spring Ordered is optional at this boundary.
        }
        return getOrder(candidate.getClass(), defaultOrder);
    }

    static int getOrder(Class<?> clazz, int defaultOrder) {
        try {
            Class<?> orderUtilsClass = Class.forName(
                    "org.springframework.core.annotation.OrderUtils");
            var method = orderUtilsClass.getMethod("getOrder", Class.class, int.class);
            return (int) method.invoke(null, clazz, defaultOrder);
        } catch (ReflectiveOperationException e) {
            return getJakartaPriority(clazz, defaultOrder);
        }
    }

    @SuppressWarnings("unchecked")
    private static int getJakartaPriority(Class<?> clazz, int defaultOrder) {
        try {
            Class<? extends Annotation> priorityClass =
                    (Class<? extends Annotation>) Class.forName("jakarta.annotation.Priority");
            Annotation priority = clazz.getAnnotation(priorityClass);
            if (priority != null) {
                var valueMethod = priorityClass.getMethod("value");
                return (int) valueMethod.invoke(priority);
            }
        } catch (ReflectiveOperationException ignored) {
            // jakarta.annotation not available
        }
        return defaultOrder;
    }
}
