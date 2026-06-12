package com.orion.api.filter;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明 Filter 适用的交换类型。
 *
 * <p>未声明时，新 Filter 默认适用于所有交换类型；旧 {@code PipelineBehavior}
 * 兼容路径默认仅适用于命令。</p>
 *
 * <p>使用红线：</p>
 * <ul>
 *   <li>有副作用或只支持单一类型的 Filter 必须使用具名类并声明本注解；
 *   lambda/匿名实现无法携带本注解，只适合无副作用、跨类型安全的 Filter。</li>
 *   <li>泛型参数不是路由条件。类似 {@code Filter<CommandExchange>} 的实现如果不声明
 *   {@code @FilterType(COMMAND)}，仍会进入查询链并可能在运行期发生类型转换错误。</li>
 * </ul>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface FilterType {

    ExchangeType[] value();
}
