package com.orion.spring.scan;

import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 激活 Orion handler 扫描——将 {@link OrionHandlerBeanDefinitionRegistrar}
 * 导入 Spring 上下文。
 *
 * <p>业务工程不显式引入此注解也可正常工作：{@code orion-spring-boot-starter}
 * 已在 AutoConfiguration 中 {@code @Import(OrionHandlerBeanDefinitionRegistrar.class)}。</p>
 *
 * <pre>{@code
 * @Configuration
 * @EnableOrionHandlers(basePackages = "com.example.handler")
 * public class AppConfig { }
 * }</pre>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Import(OrionHandlerBeanDefinitionRegistrar.class)
public @interface EnableOrionHandlers {

    /** 待扫描的 handler 包路径。默认空，由调用方指定。 */
    String[] basePackages() default {};
}