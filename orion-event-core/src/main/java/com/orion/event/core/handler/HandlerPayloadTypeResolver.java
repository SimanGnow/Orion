package com.orion.event.core.handler;

import com.orion.api.event.DomainEvent;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Objects;

/**
 * Resolves the concrete domain-event payload declared by a generic handler contract.
 */
public final class HandlerPayloadTypeResolver {

    private HandlerPayloadTypeResolver() {
    }

    public static Class<? extends DomainEvent> resolve(Object handler, Class<?> handlerContract) {
        Objects.requireNonNull(handler, "handler must not be null");
        Objects.requireNonNull(handlerContract, "handlerContract must not be null");
        Class<?> resolved = resolve(handler.getClass(), handlerContract);
        if (resolved == null || !DomainEvent.class.isAssignableFrom(resolved)) {
            throw new IllegalArgumentException(
                    "Unable to resolve " + handlerContract.getSimpleName()
                            + " event type: " + handler.getClass().getName());
        }
        return resolved.asSubclass(DomainEvent.class);
    }

    private static Class<?> resolve(Class<?> type, Class<?> handlerContract) {
        for (Type genericInterface : type.getGenericInterfaces()) {
            Class<?> resolved = resolve(genericInterface, handlerContract);
            if (resolved != null) {
                return resolved;
            }
        }

        Type genericSuperclass = type.getGenericSuperclass();
        if (genericSuperclass != null) {
            Class<?> resolved = resolve(genericSuperclass, handlerContract);
            if (resolved != null) {
                return resolved;
            }
        }

        Class<?> superclass = type.getSuperclass();
        if (superclass != null && superclass != Object.class) {
            return resolve(superclass, handlerContract);
        }
        return null;
    }

    private static Class<?> resolve(Type type, Class<?> handlerContract) {
        if (type instanceof ParameterizedType parameterizedType) {
            Type rawType = parameterizedType.getRawType();
            if (rawType instanceof Class<?> rawClass) {
                if (handlerContract.isAssignableFrom(rawClass)) {
                    return toClass(parameterizedType.getActualTypeArguments()[0]);
                }
                return resolve(rawClass, handlerContract);
            }
        }
        if (type instanceof Class<?> rawClass) {
            return resolve(rawClass, handlerContract);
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
        return null;
    }
}
