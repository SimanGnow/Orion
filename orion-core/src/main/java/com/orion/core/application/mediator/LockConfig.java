package com.orion.core.application.mediator;

import lombok.Getter;

import java.util.concurrent.TimeUnit;

@Getter
public class LockConfig {
    String lockKey;
    long timeout = 60;
    TimeUnit unit = TimeUnit.SECONDS;

    public LockConfig(String lockKey, long timeout, TimeUnit unit) {
        this.lockKey = lockKey;
        this.timeout = timeout;
        this.unit = unit;
    }

    public LockConfig(String lockKey) {
        this.lockKey = lockKey;
    }
}
