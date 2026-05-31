package com.orion.core.lock;

/**
 * 锁对象抽象。
 *
 * @deprecated 迁移到 {@link com.orion.lock.LockAdapter}（P1-3）。
 *             旧类型 extends 新类型，返回旧实例仍兼容新接口。
 *             P1-9 删除。
 */
@Deprecated
public class LockAdapter extends com.orion.lock.LockAdapter {

    public LockAdapter(Object lock, com.orion.lock.DistributedLock locker) {
        super(lock, locker);
    }
}
