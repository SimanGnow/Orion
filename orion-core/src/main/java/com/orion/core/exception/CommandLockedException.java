package com.orion.core.exception;

public class CommandLockedException extends RuntimeException {
    public CommandLockedException(String lockKey) {
        super("command processing - lockKey : " + lockKey);
    }
}
