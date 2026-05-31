package com.orion.api.command;

/**
 * 查询标记接口——纯业务契约，零基础设施依赖。
 *
 * @param <R> 查询执行返回类型
 */
public interface Query<R> extends Request {
}