package com.orion.core.application;

/**
 * 请求处理器使用 API {@link com.orion.api.command.Request} 契约。
 */
public interface RequestHandler<T extends com.orion.api.command.Request, R> {
    R exec(T request);
}
