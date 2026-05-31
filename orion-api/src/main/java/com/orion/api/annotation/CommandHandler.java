package com.orion.api.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 命令处理器标记注解——纯业务契约。
 *
 * <p>不依赖 Spring {@code @Service} 元注解；由
 * {@code orion-spring} 模块的
 * {@code OrionHandlerBeanDefinitionRegistrar} 主动扫描并注册为 Spring Bean。</p>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface CommandHandler {
}