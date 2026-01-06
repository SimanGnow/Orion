package com.orion.core.exception;

/**
 * 事件保存异常
 */
public class OrionEventSaveException extends RuntimeException {
    
    public OrionEventSaveException(String message) {
        super(message);
    }
    
    public OrionEventSaveException(String message, Throwable cause) {
        super(message, cause);
    }
}