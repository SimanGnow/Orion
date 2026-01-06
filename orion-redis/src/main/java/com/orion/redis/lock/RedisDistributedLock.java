package com.orion.redis.lock;

import com.orion.core.exception.OrionLockException;
import com.orion.core.lock.DistributedLock;
import com.orion.core.lock.LockAdapter;
import lombok.AllArgsConstructor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.concurrent.TimeUnit;

@AllArgsConstructor
public class RedisDistributedLock implements DistributedLock {
    private final RedissonClient redisson;
    private final static String LOCK_KEY_PREFIX = "LOCK_KEY";

    private LockAdapter getLock(String key, boolean isFair) {
        RLock lock;
        if (isFair) {
            lock = redisson.getFairLock(LOCK_KEY_PREFIX + ":" + key);
        } else {
            lock =  redisson.getLock(LOCK_KEY_PREFIX + ":" + key);
        }
        return new LockAdapter(lock, this);
    }

    @Override
    public LockAdapter acquire(String key, long leaseTime, TimeUnit unit, boolean isFair) {
        LockAdapter LockAdapter = getLock(key, isFair);
        RLock lock = (RLock)LockAdapter.getLock();
        lock.lock(leaseTime, unit);
        return LockAdapter;
    }

    @Override
    public LockAdapter tryAcquire(String key, long waitTime, long leaseTime, TimeUnit unit, boolean isFair) throws InterruptedException {
        LockAdapter LockAdapter = getLock(key, isFair);
        RLock lock = (RLock)LockAdapter.getLock();
        if (lock.tryLock(waitTime, leaseTime, unit)) {
            return LockAdapter;
        }
        return null;
    }

    @Override
    public void release(Object lock) {
        if (lock != null) {
            if (lock instanceof RLock rLock) {
                if (rLock.isLocked()) {
                    rLock.unlock();
                }
            } else {
                throw new OrionLockException("锁类型不匹配");
            }
        }
    }
}
