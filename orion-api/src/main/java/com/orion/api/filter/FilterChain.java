package com.orion.api.filter;

/**
 * 同步 Filter 链。
 *
 * @param <T> 交换上下文类型
 */
@FunctionalInterface
public interface FilterChain<T extends Exchange<?>> {

    void next(T exchange) throws Exception;
}
