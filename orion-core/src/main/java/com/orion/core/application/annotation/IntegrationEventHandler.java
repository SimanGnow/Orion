package com.orion.core.application.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 集成事件处理器注解
 * 标记该类为集成事件处理器
 * 
 * topic 将从 IntegrationEvent.getTopic() 自动获取
 * group 将从处理器类名自动生成
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface IntegrationEventHandler {
    /**
     * 消费者组名称
     * 如果为空，则从处理器类名自动生成
     */
    String group() default "";
}
