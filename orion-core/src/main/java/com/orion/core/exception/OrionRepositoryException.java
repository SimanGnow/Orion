package com.orion.core.exception;

/**
 * 仓储层异常
 */
public class OrionRepositoryException extends RuntimeException {
    
    public OrionRepositoryException(String message) {
        super(message);
    }
    
    public OrionRepositoryException(String message, Throwable cause) {
        super(message, cause);
    }
}