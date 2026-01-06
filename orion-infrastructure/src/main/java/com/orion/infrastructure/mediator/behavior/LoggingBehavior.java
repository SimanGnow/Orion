package com.orion.infrastructure.mediator.behavior;

import com.orion.core.application.Request;
import com.orion.core.application.mediator.PipelineBehavior;
import lombok.extern.slf4j.Slf4j;

/**
 * 日志行为 - 记录请求处理日志和性能指标
 */
@Slf4j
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
}
