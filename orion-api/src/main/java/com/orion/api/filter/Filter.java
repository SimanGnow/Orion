package com.orion.api.filter;

/**
 * 同步 Filter 抽象。
 *
 * <p>Filter 可以通过不调用 {@code next.next(exchange)} 短路后续链路。
 * 发生短路时必须自行调用 {@link Exchange#setResult(Object)} 写入返回值；
 * 否则 {@code Mediator#send(...)} 会按空结果返回。</p>
 *
 * @param <T> 交换上下文类型
 */
@FunctionalInterface
public interface Filter<T extends Exchange<?>> {

    /**
     * 处理当前交换上下文。
     *
     * <p>调用 {@code next.next(exchange)} 表示继续执行后续 Filter 或终结派发；
     * 不调用则表示短路，短路 Filter 负责设置最终结果。</p>
     */
    void filter(T exchange, FilterChain<T> next) throws Exception;

    /**
     * Filter 排序值，值越小越先执行。
     */
    default int order() {
        return 0;
    }
}
