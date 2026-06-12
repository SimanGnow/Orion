package com.orion.core.application.mediator;

import com.orion.api.command.Request;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.Filter;
import com.orion.api.filter.FilterChain;

/**
 * P1-2: T 的 bound 从 {@link com.orion.core.application.Request}（旧路径）
 * 切换到 {@link com.orion.api.command.Request}（新路径）。
 *
 * @deprecated P2-2 起迁移到 {@link Filter}。旧接口保留为命令链兼容 shim。
 */
@Deprecated
@FunctionalInterface
public interface PipelineBehavior<T extends Request, R> extends Filter<Exchange<T>> {
    R handle(T request, Next<T, R> next);

    @Override
    @SuppressWarnings("unchecked")
    default void filter(Exchange<T> exchange, FilterChain<Exchange<T>> next) throws Exception {
        R result = handle(exchange.request(), request -> {
            try {
                next.next(exchange);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            return (R) exchange.result();
        });
        exchange.setResult(result);
    }

    interface Next<T extends Request, R> {
        R invoke(T request);
    }
}
