package com.orion.core.util;

import lombok.experimental.UtilityClass;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.ResolvableType;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Arrays;

@UtilityClass
public class ClassUtil {
    /**
     * 获取指定类或接口泛型参数类型
     *
     * @param obj
     * @param typeArgumentIndex
     * @param superClasses
     * @return
     */
    public Class<?> resolveGenericTypeClass(Object obj, int typeArgumentIndex, Class<?>... superClasses) {
        Class<?> clazz = AopUtils.getTargetClass(obj);
        return resolveGenericTypeClass(clazz, typeArgumentIndex, superClasses);
    }

    public Class<?> resolveGenericTypeClass(Class<?> clazz, int typeArgumentIndex, Class<?>... superClasses) {
        ParameterizedType parameterizedType = null;
        if (Arrays.stream(superClasses).anyMatch(
                superClass -> superClass.equals(ResolvableType.forType(clazz.getGenericSuperclass()).toClass()))
        ) {
            parameterizedType = (ParameterizedType) clazz.getGenericSuperclass();
        } else {
            for (Type type : clazz.getGenericInterfaces()) {
                if (Arrays.stream(superClasses).anyMatch(
                        superClass -> superClass.equals(ResolvableType.forType(type).toClass()))
                ) {
                    parameterizedType = (ParameterizedType) type;
                }
            }
        }
        if (null == parameterizedType) {
            return Object.class;
        }
        return ResolvableType.forType(
                parameterizedType.getActualTypeArguments()[typeArgumentIndex]
        ).toClass();
    }
}
