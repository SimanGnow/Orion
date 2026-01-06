package com.orion.core.exception;

/**
 * 事件处理异常
 */
public class OrionEventProcessException extends RuntimeException {
    
    public OrionEventProcessException(String message) {
        super(message);
    }
    
    public OrionEventProcessException(String message, Throwable cause) {
        super(message, cause);
    }
}