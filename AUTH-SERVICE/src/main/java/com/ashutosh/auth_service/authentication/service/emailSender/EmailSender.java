package com.ashutosh.auth_service.authentication.service.emailSender;

public interface EmailSender {

    void send(String toEmail, String subject, String body);

}
