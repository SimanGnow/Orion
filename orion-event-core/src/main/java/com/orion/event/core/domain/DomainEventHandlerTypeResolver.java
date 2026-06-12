package com.orion.event.core.domain;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;

final class DomainEventHandlerTypeResolver {

    private DomainEventHandlerTypeResolver() {
    }

    static Class<?> resolve(Object handler) {
        Class<?> resolved = resolve(handler.getClass());
        return resolved == null ? Object.class : resolved;
    }

    private static Class<?> resolve(Class<?> type) {
        for (Type genericInterface : type.getGenericInterfaces()) {
            Class<?> resolved = resolve(genericInterface);
            if (resolved != null) {
                return resolved;
            }
        }

        Type genericSuperclass = type.getGenericSuperclass();
        if (genericSuperclass != null) {
            Class<?> resolved = resolve(genericSuperclass);
            if (resolved != null) {
                return resolved;
            }
        }

        Class<?> superclass = type.getSuperclass();
        if (superclass != null && superclass != Object.class) {
            return resolve(superclass);
        }
        return null;
    }

    private static Class<?> resolve(Type type) {
        if (type instanceof ParameterizedType parameterizedType) {
            Type rawType = parameterizedType.getRawType();
            if (rawType instanceof Class<?> rawClass) {
                if (DomainEventHandler.class.isAssignableFrom(rawClass)) {
                    return toClass(parameterizedType.getActualTypeArguments()[0]);
                }
                return resolve(rawClass);
            }
        }
        if (type instanceof Class<?> rawClass) {
            return resolve(rawClass);
        }
        return null;
    }

    private static Class<?> toClass(Type type) {
        if (type instanceof Class<?> clazz) {
            return clazz;
        }
        if (type instanceof ParameterizedType parameterizedType
                && parameterizedType.getRawType() instanceof Class<?> clazz) {
            return clazz;
        }
        return Object.class;
    }
}
