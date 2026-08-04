package com.orion.event.transport;

/**
 * Outbox 快照的 transport target 与当前传输适配器不一致。
 */
public class TransportTargetMismatchException extends RuntimeException {

    public TransportTargetMismatchException(String message) {
        super(message);
    }
}
