package com.orion.event.core.registry;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明业务事件的逻辑类型与 schema 版本，供 {@link EventTypeRegistry} 扫描注册。
 *
 * <p>P2-4：{@code orion-spring-boot-starter-core} 的扫描器在配置的包路径下发现标注本注解的事件类，
 * 调用 {@link EventTypeRegistry#register(String, int, Class)}。业务也可不依赖注解，直接在
 * {@code @Configuration} 中手工注册。本注解为纯标记（零 Spring / 零基础设施依赖）。</p>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RegisteredEvent {

    /**
     * 业务事件类型（如 {@code order.created}）。
     */
    String type();

    /**
     * schema 版本，默认 1。
     */
    int version() default 1;
}
