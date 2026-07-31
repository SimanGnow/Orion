package com.orion.event.bus;

/**
 * Outbox 快照的 transport target 与当前 broker adapter 不一致。
 */
public class TransportTargetMismatchException extends RuntimeException {

    public TransportTargetMismatchException(String message) {
        super(message);
    }
}
