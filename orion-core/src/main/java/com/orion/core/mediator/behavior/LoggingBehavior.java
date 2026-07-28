package com.orion.core.mediator.behavior;

import com.orion.api.command.Request;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.ExchangeType;
import com.orion.api.filter.Filter;
import com.orion.api.filter.FilterChain;
import com.orion.api.filter.FilterType;
import lombok.extern.slf4j.Slf4j;

/**
 * 日志行为 - 记录请求处理日志和性能指标。
 * P1-2: bound 从旧 {@code com.orion.core.application.Request} 切换到新 {@code com.orion.api.command.Request}。
 */
@Slf4j
@FilterType({ExchangeType.COMMAND, ExchangeType.QUERY})
public class LoggingBehavior implements Filter<Exchange<Request>> {

    @Override
    public void filter(Exchange<Request> exchange, FilterChain<Exchange<Request>> next) throws Exception {
        Request request = exchange.request();
        String requestName = request.getClass().getSimpleName();
        log.info("Processing request: {}", requestName);
        long start = System.currentTimeMillis();
        try {
            next.next(exchange);
            log.info("Request {} completed in {} ms", requestName, System.currentTimeMillis() - start);
        } catch (RuntimeException ex) {
            log.error("Request {} failed after {} ms", requestName, System.currentTimeMillis() - start, ex);
            throw ex;
        } catch (Exception ex) {
            log.error("Request {} failed after {} ms", requestName, System.currentTimeMillis() - start, ex);
            throw new RuntimeException(ex);
        }
    }

    @Override
    public int order() {
        return 100;
    }
}
