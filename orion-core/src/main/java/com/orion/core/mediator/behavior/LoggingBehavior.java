package com.orion.core.mediator.behavior;

import com.orion.api.command.Request;
import com.orion.api.filter.ExchangeType;
import com.orion.api.filter.FilterType;
import com.orion.core.application.mediator.PipelineBehavior;
import lombok.extern.slf4j.Slf4j;

/**
 * 日志行为 - 记录请求处理日志和性能指标。
 * P1-2: bound 从旧 {@code com.orion.core.application.Request} 切换到新 {@code com.orion.api.command.Request}。
 */
@Slf4j
@FilterType({ExchangeType.COMMAND, ExchangeType.QUERY})
public class LoggingBehavior implements PipelineBehavior<Request, Object> {

    @Override
    public Object handle(Request request, Next<Request, Object> next) {
        String requestName = request.getClass().getSimpleName();
        log.info("Processing request: {}", requestName);
        long start = System.currentTimeMillis();
        try {
            Object result = next.invoke(request);
            log.info("Request {} completed in {} ms", requestName, System.currentTimeMillis() - start);
            return result;
        } catch (RuntimeException ex) {
            log.error("Request {} failed after {} ms", requestName, System.currentTimeMillis() - start, ex);
            throw ex;
        }
    }

    @Override
    public int order() {
        return 100;
    }
}
