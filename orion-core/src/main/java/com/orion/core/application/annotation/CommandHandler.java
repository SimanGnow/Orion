package com.orion.core.application.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * @deprecated 迁移到 {@link com.orion.api.annotation.CommandHandler}（P1-2）。
 *             本注解已移除 {@code @Service} 元注解——Spring 不再自动扫描；
 *             改为由 {@code orion-spring} 的 {@code OrionHandlerBeanDefinitionRegistrar}
 *             主动扫描新旧两套包路径并注册为 Spring Bean。
 *             P1-9 删除此别名。
 */
@Deprecated
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface CommandHandler {
}