package com.ashutosh.auth_service.authentication.service.captcha;

import com.ashutosh.auth_service.authentication.dto.ReCaptchaVerifyResponseDto;
import com.ashutosh.auth_service.authentication.exception.CaptchaServiceUnavailableException;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@Service
public class TurnstileCaptchaService {

    private static final String CLOUDFLARE_DUMMY_TEST_SECRET = "1x0000000000000000000000000000000AA";

    private final String secretKey;
    private final String verifyUrl;
    private final Environment environment;
    private final RestClient restClient;

    @Autowired
    public TurnstileCaptchaService(
            @Value("${turnstile.secret-key}") String secretKey,
            @Value("${turnstile.verify-url:https://challenges.cloudflare.com/turnstile/v0/siteverify}") String verifyUrl,
            Environment environment) {
        this(secretKey, verifyUrl, environment, buildDefaultRestClient());
    }

    TurnstileCaptchaService(
            String secretKey,
            String verifyUrl,
            Environment environment,
            RestClient restClient) {
        this.secretKey = secretKey;
        this.verifyUrl = verifyUrl;
        this.environment = environment;
        this.restClient = restClient;
    }

    private static RestClient buildDefaultRestClient() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(2000);
        requestFactory.setReadTimeout(3000);
        return RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    @PostConstruct
    public void validateConfiguration() {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException("turnstile.secret-key must not be blank");
        }
        if (verifyUrl == null || verifyUrl.isBlank()) {
            throw new IllegalStateException("turnstile.verify-url must not be blank");
        }
        if (environment != null && Arrays.asList(environment.getActiveProfiles()).contains("prod")
                && CLOUDFLARE_DUMMY_TEST_SECRET.equals(secretKey.trim())) {
            throw new IllegalStateException("Dummy Turnstile test secret key is forbidden in prod profile");
        }
    }

    public boolean verify(String token, String clientIp) {
        Map<String, String> payload = new HashMap<>();
        payload.put("secret", secretKey);
        payload.put("response", token);
        if (clientIp != null && !clientIp.isBlank()) {
            payload.put("remoteip", clientIp);
        }

        try {
            ReCaptchaVerifyResponseDto response = restClient.post()
                    .uri(verifyUrl)
                    .body(payload)
                    .retrieve()
                    .body(ReCaptchaVerifyResponseDto.class);

            if (response == null) {
                throw new CaptchaServiceUnavailableException("Empty response from Turnstile verification endpoint");
            }

            log.debug("Turnstile verification success={}", response.isSuccess());
            return response.isSuccess();
        } catch (RestClientException e) {
            log.error("Turnstile verification upstream error: {}", e.getMessage());
            throw new CaptchaServiceUnavailableException("Captcha verification service unavailable", e);
        }
    }
}
