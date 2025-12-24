package com.orion.infrastructure.mediator.lock;

public class CommandLockedException extends RuntimeException {
    public CommandLockedException(String lockKey) {
        super("Command is already running for key: " + lockKey);
    }
}
