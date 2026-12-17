package com.ashutosh.auth_service.authentication.exception;

public class CaptchaServiceUnavailableException extends RuntimeException {

    public CaptchaServiceUnavailableException(String message) {
        super(message);
    }

    public CaptchaServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
