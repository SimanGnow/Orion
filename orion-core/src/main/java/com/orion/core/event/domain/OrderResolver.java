package com.orion.core.event.domain;

import java.lang.annotation.Annotation;

/**
 * 顺序解析工具——在不依赖 Spring 的情况下获取 handler 排序值。
 * <p>
 * 策略：反射探测 Spring {@code OrderUtils}；若 classpath 上无 Spring，
 * 或类上无该注解，则回退到 {@code jakarta.annotation.Priority}，
 * 再无则返回 {@code defaultOrder}。
 */
final class OrderResolver {

    private OrderResolver() {
    }

    static int getOrder(Class<?> clazz, int defaultOrder) {
        try {
            Class<?> orderUtilsClass = Class.forName(
                    "org.springframework.core.annotation.OrderUtils");
            var method = orderUtilsClass.getMethod("getOrder", Class.class, int.class);
            return (int) method.invoke(null, clazz, defaultOrder);
        } catch (ReflectiveOperationException e) {
            // Spring not on classpath — check for jakarta.annotation.Priority as fallback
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
            // jakarta.annotation not available either
        }
        return defaultOrder;
    }
}
