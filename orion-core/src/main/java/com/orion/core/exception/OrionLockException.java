package com.orion.core.exception;

/**
 * @deprecated 已迁至 {@link com.orion.lock.core.exception.OrionLockException}（P1-9 Step 3）。
 * 兼容旧 import 的转发壳；请更新 import 到 {@code com.orion.lock.core.exception}。
 * 下一大版本删除。
 */
@Deprecated
public class OrionLockException extends com.orion.lock.core.exception.OrionLockException {

    public OrionLockException(String message) {
        super(message);
    }
}
