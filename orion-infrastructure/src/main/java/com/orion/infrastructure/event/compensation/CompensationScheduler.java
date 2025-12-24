package com.orion.infrastructure.event.compensation;

import jakarta.annotation.Resource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.concurrent.TimeUnit;

@Slf4j
@RequiredArgsConstructor
public class CompensationScheduler {
    @Resource
    private EventCompensator eventCompensator;

    @Resource
    private RedissonClient redissonClient;

    private final int LIMIT;

    public void compensation() {
        String lockName = "outbox:process-failed-events";
        RLock lock = redissonClient.getLock(lockName);
        try {
            boolean lockAcquired = lock.tryLock(5, -1, TimeUnit.SECONDS);
            if (!lockAcquired) {
                return;
            }

            eventCompensator.compensate(LIMIT, 5);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        } finally {
            if (lock.isLocked() && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }
}
