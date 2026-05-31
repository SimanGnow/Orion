package com.orion.api.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 集成事件主题注解——纯业务契约。
 *
 * <p>用于指定 {@code IntegrationEvent} 的 topic 名称。</p>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface Subscribe {
    String value() default "";
}