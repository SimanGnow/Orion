package com.orion.core.application.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * @deprecated 迁移到 {@link com.orion.api.annotation.Subscribe}（P1-2）。
 *             P1-9 删除此别名。
 */
@Deprecated
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface Subscribe {
    String value() default "";
}