package com.orion.core.application.mediator.impl;

import jakarta.annotation.Priority;

final class FilterOrderResolver {

    private FilterOrderResolver() {
    }

    static int getOrder(Class<?> type, int defaultOrder) {
        Integer springOrder = getSpringOrder(type);
        if (springOrder != null) {
            return springOrder;
        }
        Priority priority = type.getAnnotation(Priority.class);
        return priority != null ? priority.value() : defaultOrder;
    }

    private static Integer getSpringOrder(Class<?> type) {
        try {
            Class<?> orderUtilsClass = Class.forName("org.springframework.core.annotation.OrderUtils");
            var method = orderUtilsClass.getMethod("getOrder", Class.class);
            return (Integer) method.invoke(null, type);
        } catch (Exception ignored) {
            return null;
        }
    }
}
