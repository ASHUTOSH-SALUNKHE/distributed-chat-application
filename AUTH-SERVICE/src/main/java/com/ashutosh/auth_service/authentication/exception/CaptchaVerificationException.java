package com.ashutosh.auth_service.authentication.exception;

public class CaptchaVerificationException extends RuntimeException {

    public CaptchaVerificationException(String message) {
        super(message);
    }

    // Add this — preserves original stack trace
    public CaptchaVerificationException(String message, Throwable cause) {
        super(message, cause);
    }
}
