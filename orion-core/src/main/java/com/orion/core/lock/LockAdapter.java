package com.orion.core.lock;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

/**
 * 锁对象抽象。
 *
 * @deprecated 迁移到 {@link com.orion.lock.LockAdapter}（P1-3）。
 *             P1-9 删除。
 */
@Deprecated
@AllArgsConstructor
public class LockAdapter implements AutoCloseable {
    @Getter
    private final Object lock;

    private final DistributedLock locker;

    @Override
    public void close() throws Exception {
        locker.release(lock);
    }
}
