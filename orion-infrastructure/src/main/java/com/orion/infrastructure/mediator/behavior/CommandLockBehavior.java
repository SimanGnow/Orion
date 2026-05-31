package com.orion.infrastructure.mediator.behavior;

import com.orion.api.command.Request;
import com.orion.core.application.mediator.CommandLock;
import com.orion.core.application.mediator.LockConfig;
import com.orion.core.application.mediator.PipelineBehavior;
import com.orion.core.lock.DistributedLock;
import com.orion.core.lock.LockAdapter;
import com.orion.core.exception.CommandLockedException;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;

/**
 * 命令锁行为 - 处理分布式锁逻辑。
 * P1-2: bound 从旧 {@code com.orion.core.application.Request} 切换到新 {@code com.orion.api.command.Request}。
 */
@RequiredArgsConstructor
public class CommandLockBehavior implements PipelineBehavior<Request, Object> {
    private final DistributedLock distributedLock;

    @Override
    @SneakyThrows
    public Object handle(Request request, Next<Request, Object> next) {
        if (!(request instanceof CommandLock lockAware)) {
            return next.invoke(request);
        }

        LockConfig lockConfig = lockAware.config();
        try (LockAdapter lock = distributedLock.tryAcquire(lockConfig.getLockKey(), lockConfig.getTimeout(), lockConfig.getUnit())) {
            if (lock == null) {
                throw new CommandLockedException(lockConfig.getLockKey());
            }
            return next.invoke(request);
        }
    }
}
