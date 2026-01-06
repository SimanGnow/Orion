package com.orion.core.lock;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

/**
 * 锁对象抽象
 */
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
