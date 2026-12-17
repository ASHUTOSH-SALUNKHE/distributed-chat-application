package com.ashutosh.auth_service.authentication.service.emailSender;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

@Service
@Primary
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "app.mail.provider", havingValue = "smtp", matchIfMissing = true)
public class SmtpEmailSender implements EmailSender {

    private final JavaMailSender javaMailSender;

    @Value("${app.mail.from:noreply@chatapp.local}")
    private String fromEmail;

    @Override
    public void send(String toEmail, String subject, String body) {
        try {
            log.info("Sending email via SMTP to {}", toEmail);

            MimeMessage message = javaMailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            helper.setFrom(fromEmail);
            helper.setTo(toEmail);
            helper.setSubject(subject);

            String plainText = body == null ? "" : body;
            String htmlContent = buildHtmlEmail(subject, plainText);
            helper.setText(plainText, htmlContent);

            javaMailSender.send(message);

            log.info("Email sent successfully via SMTP to {}", toEmail);
        } catch (MessagingException | MailException e) {
            log.error("Failed to send email via SMTP to {}", toEmail, e);
            throw new RuntimeException("Failed to send email", e);
        }
    }

    private String buildHtmlEmail(String subject, String plainBody) {
        String escapedSubject = HtmlUtils.htmlEscape(subject == null ? "" : subject);
        String escapedBody = HtmlUtils.htmlEscape(plainBody).replace("\n", "<br/>");
        return """
                <!DOCTYPE html>
                <html lang="en">
                <body style="font-family: Arial, sans-serif; color: #1f2937; line-height: 1.6; padding: 24px;">
                  <div style="max-width: 520px; margin: 0 auto; border: 1px solid #e5e7eb; border-radius: 8px; padding: 24px;">
                    <h2 style="margin-top: 0; color: #111827;">%s</h2>
                    <p style="font-size: 15px;">%s</p>
                  </div>
                </body>
                </html>
                """.formatted(escapedSubject, escapedBody);
    }
}
