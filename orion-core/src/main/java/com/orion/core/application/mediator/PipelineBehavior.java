package com.orion.core.application.mediator;

import com.orion.api.command.Request;

/**
 * P1-2: T 的 bound 从 {@link com.orion.core.application.Request}（旧路径）
 * 切换到 {@link com.orion.api.command.Request}（新路径）。
 */
@FunctionalInterface
public interface PipelineBehavior<T extends Request, R> {
    R handle(T request, Next<T, R> next);

    interface Next<T extends Request, R> {
        R invoke(T request);
    }
}