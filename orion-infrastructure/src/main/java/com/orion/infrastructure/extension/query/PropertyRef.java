package com.orion.infrastructure.extension.query;

import java.io.Serializable;
import java.lang.invoke.SerializedLambda;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.function.Function;

@FunctionalInterface
public interface PropertyRef<T, R> extends Function<T, R>, Serializable {

    static <T, R> String name(PropertyRef<T, R> fn) {
        try {
            Method writeReplace = fn.getClass().getDeclaredMethod("writeReplace");
            writeReplace.setAccessible(true);
            Object sl = writeReplace.invoke(fn);
            if (!(sl instanceof SerializedLambda lambda)) {
                throw new IllegalStateException("Not a SerializedLambda: " + sl);
            }
            String impl = lambda.getImplMethodName();
            // getter: getXxx / isXxx -> xxx
            if (impl.startsWith("get") && impl.length() > 3) {
                return decap(impl.substring(3));
            }
            if (impl.startsWith("is") && impl.length() > 2) {
                return decap(impl.substring(2));
            }
            // fallback to method name
            return impl;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to extract property name from lambda", e);
        }
    }

    private static String decap(String s) {
        if (s.isEmpty()) return s;
        if (s.length() == 1) return s.toLowerCase(Locale.ROOT);
        if (Character.isUpperCase(s.charAt(0)) && Character.isUpperCase(s.charAt(1))) {
            return s; // e.g. URL -> URL
        }
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }
}

