package com.ashutosh.auth_service.authentication.service.emailSender;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.HtmlUtils;

import java.util.List;
import java.util.Map;

@Service
@Slf4j
@ConditionalOnProperty(name = "app.mail.provider", havingValue = "resend")
public class ResendEmailSender implements EmailSender {

    private static final String RESEND_API_URL = "https://api.resend.com/emails";

    private final String resendApiKey;
    private final String fromEmail;
    private final RestClient restClient;

    public ResendEmailSender(
            @Value("${resend.api.key:}") String resendApiKey,
            @Value("${app.mail.from:noreply@chatapp.local}") String fromEmail) {
        this.resendApiKey = resendApiKey;
        this.fromEmail = fromEmail;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(3000);
        requestFactory.setReadTimeout(5000);
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public void send(String toEmail, String subject, String body) {
        if (resendApiKey == null || resendApiKey.isBlank()) {
            throw new IllegalStateException("Resend API key is not configured");
        }

        String plainText = body == null ? "" : body;
        String htmlBody = "<p>" + HtmlUtils.htmlEscape(plainText).replace("\n", "<br/>") + "</p>";

        try {
            log.info("Sending email via Resend API to {}", toEmail);
            restClient.post()
                    .uri(RESEND_API_URL)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Authorization", "Bearer " + resendApiKey)
                    .body(Map.of(
                            "from", fromEmail,
                            "to", List.of(toEmail),
                            "subject", subject,
                            "text", plainText,
                            "html", htmlBody
                    ))
                    .retrieve()
                    .toBodilessEntity();
            log.info("Email sent successfully via Resend to {}", toEmail);
        } catch (RestClientException e) {
            log.error("Failed to send email via Resend to {}: {}", toEmail, e.getMessage());
            throw new RuntimeException("Failed to send email via Resend", e);
        }
    }
}
