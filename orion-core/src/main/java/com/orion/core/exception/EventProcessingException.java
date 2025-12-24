package com.orion.core.exception;

/**
 * 事件处理异常
 */
public class EventProcessingException extends RuntimeException {
    
    public EventProcessingException(String message) {
        super(message);
    }
    
    public EventProcessingException(String message, Throwable cause) {
        super(message, cause);
    }
}