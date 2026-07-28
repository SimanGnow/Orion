package com.orion.core.mediator.behavior;

import com.orion.api.command.Request;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.ExchangeType;
import com.orion.api.filter.Filter;
import com.orion.api.filter.FilterChain;
import com.orion.api.filter.FilterType;
import com.orion.core.application.mediator.CommandLock;
import com.orion.core.application.mediator.LockConfig;
import com.orion.core.exception.CommandLockedException;
import com.orion.lock.DistributedLock;
import com.orion.lock.LockAdapter;
import lombok.RequiredArgsConstructor;

/**
 * 命令锁行为 - 处理分布式锁逻辑。
 * P1-2: bound 从旧 {@code com.orion.core.application.Request} 切换到新 {@code com.orion.api.command.Request}。
 */
@RequiredArgsConstructor
@FilterType(ExchangeType.COMMAND)
public class CommandLockBehavior implements Filter<Exchange<Request>> {
    private final DistributedLock distributedLock;

    @Override
    public void filter(Exchange<Request> exchange, FilterChain<Exchange<Request>> next) throws Exception {
        Request request = exchange.request();
        if (!(request instanceof CommandLock lockAware)) {
            nextOrWrapChecked(exchange, next);
            return;
        }

        LockConfig lockConfig = lockAware.config();
        try (LockAdapter lock = distributedLock.tryAcquire(lockConfig.getLockKey(), lockConfig.getTimeout(), lockConfig.getUnit())) {
            if (lock == null) {
                throw new CommandLockedException(lockConfig.getLockKey());
            }
            nextOrWrapChecked(exchange, next);
        }
    }

    private static void nextOrWrapChecked(Exchange<Request> exchange, FilterChain<Exchange<Request>> next)
            throws Exception {
        try {
            next.next(exchange);
        } catch (RuntimeException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        }
    }

    @Override
    public int order() {
        return 200;
    }
}
