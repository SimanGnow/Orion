package com.orion.infrastructure.mediator.behavior;

import com.orion.core.application.Request;
import com.orion.core.application.mediator.CommandLock;
import com.orion.core.application.mediator.LockConfig;
import com.orion.core.application.mediator.PipelineBehavior;
import com.orion.core.lock.DistributedLock;
import com.orion.core.lock.LockAdapter;
import com.orion.core.exception.CommandLockedException;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(0)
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
