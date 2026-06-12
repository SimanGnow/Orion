package com.orion.api.filter;

/**
 * Filter 链中的请求上下文。
 *
 * @param <REQ> 请求类型
 */
public interface Exchange<REQ> {

    /**
     * 当前交换类型。
     */
    ExchangeType type();

    /**
     * 原始请求对象。
     */
    REQ request();

    /**
     * 读取链路内临时属性。
     */
    <V> V attribute(String key);

    /**
     * 写入链路内临时属性。
     */
    void setAttribute(String key, Object value);

    /**
     * 当前返回值。终结派发或短路 Filter 应写入该值。
     */
    Object result();

    /**
     * 设置最终返回值。短路 Filter 不继续调用 {@link FilterChain#next(Exchange)}
     * 时必须自行设置结果。
     */
    void setResult(Object result);
}
