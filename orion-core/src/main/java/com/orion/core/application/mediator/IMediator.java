package com.orion.core.application.mediator;

import com.orion.api.command.Request;

/**
 * P1-2: {@link #send} 参数从 {@link com.orion.core.application.Request}（旧路径）
 * 切换到 {@link com.orion.api.command.Request}（新路径）。
 * 旧 {@code Request} extends 新 {@code Request}，兼容旧调用方。
 */
public interface IMediator {
    <T> T send(Request request);
}