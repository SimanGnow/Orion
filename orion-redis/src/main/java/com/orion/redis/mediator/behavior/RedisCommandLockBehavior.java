package com.orion.redis.mediator.behavior;

import com.orion.core.application.Request;
import com.orion.core.application.mediator.CommandLock;
import com.orion.core.application.mediator.LockConfig;
import com.orion.core.application.mediator.PipelineBehavior;
import com.orion.infrastructure.mediator.lock.CommandLockedException;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(0)
@RequiredArgsConstructor
public class RedisCommandLockBehavior implements PipelineBehavior<Request, Object> {
    private final RedissonClient redissonClient;

    @Override
    public Object handle(Request request, Next<Request, Object> next) {
        if (!(request instanceof CommandLock lockAware)) {
            return next.invoke(request);
        }

        LockConfig lockConfig = lockAware.config();
        RLock lock = redissonClient.getLock(lockConfig.getLockKey());
        try {
            if (!lock.tryLock()) {
                throw new CommandLockedException(lockConfig.getLockKey());
            }

            return next.invoke(request);
        } finally {
            if (lock.isLocked() && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }

    }
}
