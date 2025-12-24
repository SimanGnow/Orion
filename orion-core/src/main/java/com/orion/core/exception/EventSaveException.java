package com.orion.core.exception;

/**
 * 事件保存异常
 */
public class EventSaveException extends RuntimeException {
    
    public EventSaveException(String message) {
        super(message);
    }
    
    public EventSaveException(String message, Throwable cause) {
        super(message, cause);
    }
}