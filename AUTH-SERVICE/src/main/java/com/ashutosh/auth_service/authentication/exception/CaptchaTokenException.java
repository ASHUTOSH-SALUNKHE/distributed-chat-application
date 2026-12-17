package com.ashutosh.auth_service.authentication.exception;

public class CaptchaTokenException extends RuntimeException {
    public CaptchaTokenException(String message) {
        super(message);
    }

    public CaptchaTokenException(String message, Throwable cause) {
        super(message, cause);
    }
}
