package com.orion.core.lock;

import java.util.concurrent.TimeUnit;

/**
 * @deprecated 迁移到 {@link com.orion.lock.DistributedLock}（P1-3）。
 *             旧路径保留兼容——重新声明全部 acquire/tryAcquire
 *             协变返回旧 {@link LockAdapter}，保证旧调用方编译通过。
 *             P1-9 删除。
 */
@Deprecated
public interface DistributedLock extends com.orion.lock.DistributedLock {

    @Override
    LockAdapter acquire(String key, long leaseTime, TimeUnit unit, boolean isFair) throws Exception;

    @Override
    default LockAdapter acquire(String key, long leaseTime, TimeUnit unit) throws Exception {
        return (LockAdapter) com.orion.lock.DistributedLock.super.acquire(key, leaseTime, unit);
    }

    @Override
    default LockAdapter acquire(String key, boolean isFair) throws Exception {
        return (LockAdapter) com.orion.lock.DistributedLock.super.acquire(key, isFair);
    }

    @Override
    default LockAdapter acquire(String key) throws Exception {
        return (LockAdapter) com.orion.lock.DistributedLock.super.acquire(key);
    }

    @Override
    LockAdapter tryAcquire(String key, long waitTime, long leaseTime,
                           TimeUnit unit, boolean isFair) throws Exception;

    @Override
    default LockAdapter tryAcquire(String key, long waitTime, long leaseTime,
                                    TimeUnit unit) throws Exception {
        return (LockAdapter) com.orion.lock.DistributedLock.super.tryAcquire(key, waitTime, leaseTime, unit);
    }

    @Override
    default LockAdapter tryAcquire(String key, long waitTime, TimeUnit unit,
                                    boolean isFair) throws Exception {
        return (LockAdapter) com.orion.lock.DistributedLock.super.tryAcquire(key, waitTime, unit, isFair);
    }

    @Override
    default LockAdapter tryAcquire(String key, long waitTime, TimeUnit unit) throws Exception {
        return (LockAdapter) com.orion.lock.DistributedLock.super.tryAcquire(key, waitTime, unit);
    }
}
