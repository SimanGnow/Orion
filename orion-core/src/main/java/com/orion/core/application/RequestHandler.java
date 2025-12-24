package com.orion.core.application;

public interface RequestHandler<T extends Request, R> {
    R exec(T request);
}