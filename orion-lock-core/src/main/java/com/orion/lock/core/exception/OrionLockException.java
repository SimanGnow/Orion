package com.orion.lock.core.exception;

/**
 * 分布式锁操作失败时抛出的运行时异常。
 *
 * <p>锁领域异常归位于 {@code orion-lock-core}，由锁实现和调用方共同使用。</p>
 */
public class OrionLockException extends RuntimeException {

    public OrionLockException(String message) {
        super(message);
    }
}
