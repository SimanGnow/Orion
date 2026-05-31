package com.orion.core.application;

/**
 * P1-2: T 的 bound 从 {@link Request}（旧路径）切换到 {@link com.orion.api.command.Request}（新路径）。
 * 旧 {@code Request} extends 新 {@code Request}，兼容旧 Command/Query 实现。
 */
public interface RequestHandler<T extends com.orion.api.command.Request, R> {
    R exec(T request);
}