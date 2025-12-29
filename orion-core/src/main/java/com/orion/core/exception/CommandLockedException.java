package com.orion.core.exception;

public class CommandLockedException extends RuntimeException {
    public CommandLockedException(String lockKey) {
        super("命令执行中 - lockKey : " + lockKey);
    }
}
