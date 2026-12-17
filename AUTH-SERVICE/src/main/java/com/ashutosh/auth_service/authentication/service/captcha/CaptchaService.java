package com.ashutosh.auth_service.authentication.service.captcha;

import com.ashutosh.auth_service.authentication.exception.CaptchaVerificationException;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;

@Slf4j
@AllArgsConstructor
@Service
public class CaptchaService {

    private final TurnstileCaptchaService turnstileCaptchaService;
    private final StringRedisTemplate stringRedisTemplate;

    public String verifyAndGenerateToken(String captchaToken, String clientIp) {
        if (!turnstileCaptchaService.verify(captchaToken, clientIp)) {
            throw new CaptchaVerificationException("CAPTCHA verification failed");
        }

        String authToken = UUID.randomUUID().toString();
        stringRedisTemplate.opsForValue().set(
                "registration_token:" + authToken, "Verified", Duration.ofMinutes(5));

        log.info("Captcha verified successfully, registration token issued");
        return authToken;
    }
}
