package com.ashutosh.auth_service.authentication.service.emailSender;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EmailSenderTest {

    @Test
    void testSmtpEmailSenderSendsMultipartAndPropagatesFailure() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        SmtpEmailSender smtp = new SmtpEmailSender(mailSender);
        ReflectionTestUtils.setField(smtp, "fromEmail", "noreply@chatapp.local");

        assertDoesNotThrow(() -> smtp.send("user@chatapp.local", "ChatApp - Your Verification Code", "Code: 123456"));
        verify(mailSender).send(mimeMessage);

        doThrow(new MailSendException("SMTP unavailable")).when(mailSender).send(any(MimeMessage.class));
        assertThrows(RuntimeException.class,
                () -> smtp.send("user@chatapp.local", "ChatApp - Your Verification Code", "Code: 123456"));
    }

    @Test
    void testResendEmailSenderRejectsBlankKey() {
        ResendEmailSender resend = new ResendEmailSender("", "noreply@chatapp.local");
        assertThrows(IllegalStateException.class,
                () -> resend.send("user@chatapp.local", "Subject", "Body"));
    }
}
