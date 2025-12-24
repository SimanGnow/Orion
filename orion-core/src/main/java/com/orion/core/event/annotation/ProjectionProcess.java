package com.orion.core.event.annotation;

import org.springframework.stereotype.Component;

import java.lang.annotation.*;

/**
 * 标记一个投影处理器类，类中可以包含多个 on 方法：
 *  - 方法名固定为 on
 *  - 仅接收一个参数，且是具体的领域事件类型（DomainEvent 子类）
 * 该注解仅作为扫描标记使用
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Component
public @interface ProjectionProcess {
}

