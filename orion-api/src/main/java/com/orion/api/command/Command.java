package com.orion.api.command;

/**
 * 命令标记接口——纯业务契约，零基础设施依赖。
 *
 * @param <R> 命令执行返回类型
 */
public interface Command<R> extends Request {
}