package com.orion.redis.lock;

import com.orion.core.exception.OrionLockException;
import com.orion.core.lock.DistributedLock;
import com.orion.core.lock.LockAdapter;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.concurrent.TimeUnit;

/**
 * Redisson 实现的分布式锁。
 * P1-3: 实现旧 {@link DistributedLock}（extends 新 {@code com.orion.lock.DistributedLock}），
 * 兼容旧注入方 {@code @Autowired com.orion.core.lock.DistributedLock} 和新注入方。
 * <p>
 * P0-6 修复：{@link #release(Object)} 改用 {@link RLock#isHeldByCurrentThread()} 判定，
 * 不再用 {@link RLock#isLocked()}（后者只问「锁是否被任意线程持有」，不能验证当前线程身份）。
 * <p>
 * 释放语义：
 * <ul>
 *   <li>当前线程持有锁 → 正常 {@code unlock}</li>
 *   <li>其他线程持有锁 → 抛 {@link OrionLockException}（避免误释放他人锁）</li>
 *   <li>锁已过期或已释放（无人持有）→ 仅记录 WARN 日志，不抛异常（兼容业务侧 finally-release 模板）</li>
 * </ul>
 */
@Slf4j
@AllArgsConstructor
@SuppressWarnings("deprecation")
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
        if (lock == null) {
            return;
        }
        if (!(lock instanceof RLock rLock)) {
            throw new OrionLockException("锁类型不匹配");
        }

        // 当前线程持有 → 正常释放
        if (rLock.isHeldByCurrentThread()) {
            rLock.unlock();
            return;
        }

        // 其他线程持有 → 拒绝误释放
        if (rLock.isLocked()) {
            throw new OrionLockException("锁未被当前线程持有");
        }

        // 锁已过期或已释放 → WARN 不抛（业务侧 finally-release 模板友好）
        log.warn("锁已过期或已释放，跳过 release: {}", rLock.getName());
    }
}
