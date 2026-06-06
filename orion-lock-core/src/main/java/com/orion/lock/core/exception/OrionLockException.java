package com.orion.lock.core.exception;

/**
 * 分布式锁操作失败时抛出的运行时异常。
 *
 * <p>P1-9 Step 3：从 {@code com.orion.core.exception.OrionLockException} 迁入 orion-lock-core，
 * 把锁领域异常归位到锁抽象模块。旧位置保留 {@code @Deprecated extends} 兼容壳。</p>
 */
public class OrionLockException extends RuntimeException {

    public OrionLockException(String message) {
        super(message);
    }
}
