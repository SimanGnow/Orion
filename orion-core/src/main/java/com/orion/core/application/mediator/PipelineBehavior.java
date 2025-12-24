package com.orion.core.application.mediator;

import com.orion.core.application.Request;

@FunctionalInterface
public interface PipelineBehavior<T extends Request, R> {
    R handle(T request, Next<T, R> next);

    interface Next<T extends Request, R> {
        R invoke(T request);
    }
}