package com.orion.core.application.mediator;

import com.orion.api.command.Request;

/**
 * Mediator 只接收 API {@link com.orion.api.command.Request} 契约。
 */
public interface IMediator {
    <T> T send(Request request);
}
