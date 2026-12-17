package com.ashutosh.auth_service.authentication.service.otp;

import com.ashutosh.auth_service.authentication.service.emailSender.EmailSender;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisStringCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Slf4j
@Service
public class OtpService {

    public static final int OTP_TTL_MINUTES = 5;
    private static final int MAX_VERIFY_ATTEMPTS = 5;
    private static final int MAX_RESENDS = 3;
    private static final int RESEND_TTL_MINUTES = 10;
    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static final RedisScript<List> RESEND_GATE_SCRIPT = RedisScript.of(
            "local key = KEYS[1]\n" +
            "local ttl = tonumber(ARGV[1])\n" +
            "local max_resends = tonumber(ARGV[2])\n" +
            "local count = redis.call('INCR', key)\n" +
            "if count == 1 or redis.call('TTL', key) < 0 then\n" +
            "    redis.call('EXPIRE', key, ttl)\n" +
            "end\n" +
            "if count > max_resends then\n" +
            "    redis.call('DECR', key)\n" +
            "    local remaining_ttl = redis.call('TTL', key)\n" +
            "    return {0, remaining_ttl}\n" +
            "end\n" +
            "return {1, count}",
            List.class
    );

    private static final RedisScript<List> VERIFY_ATTEMPT_SCRIPT = RedisScript.of(
            "local codeKey = KEYS[1]\n" +
            "local attemptsKey = KEYS[2]\n" +
            "local maxAttempts = tonumber(ARGV[1])\n" +
            "local fallbackTtl = tonumber(ARGV[2])\n" +
            "local stored = redis.call('GET', codeKey)\n" +
            "if not stored then\n" +
            "    return {-1, 0, ''}\n" +
            "end\n" +
            "local attempts = redis.call('INCR', attemptsKey)\n" +
            "local ttl = redis.call('TTL', attemptsKey)\n" +
            "if ttl < 0 then\n" +
            "    local codeTtl = redis.call('TTL', codeKey)\n" +
            "    if codeTtl > 0 then\n" +
            "        redis.call('EXPIRE', attemptsKey, codeTtl)\n" +
            "    else\n" +
            "        redis.call('EXPIRE', attemptsKey, fallbackTtl)\n" +
            "    end\n" +
            "end\n" +
            "if attempts > maxAttempts then\n" +
            "    redis.call('DEL', codeKey, attemptsKey)\n" +
            "    return {0, attempts, ''}\n" +
            "end\n" +
            "return {1, attempts, stored}",
            List.class
    );

    private final StringRedisTemplate stringRedisTemplate;
    private final EmailSender emailSender;
    private final String otpHmacSecret;
    private byte[] hmacKeyBytes;

    public OtpService(
            StringRedisTemplate stringRedisTemplate,
            EmailSender emailSender,
            @Value("${otp.hmac.secret}") String otpHmacSecret) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.emailSender = emailSender;
        this.otpHmacSecret = otpHmacSecret;
        if (otpHmacSecret != null && !otpHmacSecret.isBlank()) {
            byte[] keyBytes = otpHmacSecret.getBytes(StandardCharsets.UTF_8);
            if (keyBytes.length >= 32) {
                this.hmacKeyBytes = keyBytes;
            }
        }
    }

    @PostConstruct
    public void validateSecret() {
        if (otpHmacSecret == null || otpHmacSecret.isBlank()) {
            throw new IllegalStateException("otp.hmac.secret must not be blank");
        }
        byte[] keyBytes = otpHmacSecret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException(
                    "otp.hmac.secret must be at least 32 bytes. Current length: " + keyBytes.length + " bytes");
        }
        this.hmacKeyBytes = keyBytes;
    }

    public void sendOtp(String email) {
        if (hmacKeyBytes == null) {
            validateSecret();
        }
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        String codeKey = "otp:" + normalizedEmail + ":code";
        String attemptsKey = "otp:" + normalizedEmail + ":attempts";
        String resendKey = "otp:" + normalizedEmail + ":resends";

        long resendTtlSeconds = Duration.ofMinutes(RESEND_TTL_MINUTES).getSeconds();
        List<?> gateResult = stringRedisTemplate.execute(
                RESEND_GATE_SCRIPT,
                List.of(resendKey),
                String.valueOf(resendTtlSeconds),
                String.valueOf(MAX_RESENDS)
        );

        if (gateResult != null && gateResult.size() >= 2 && toLong(gateResult.get(0)) == 0L) {
            long timeLeft = toLong(gateResult.get(1));
            throw new IllegalArgumentException(
                    "Maximum resend limit reached. Please wait " + buildWaitMessage(timeLeft) + " before trying again."
            );
        }

        String otp = generate6DigitOtp();
        String salt = UUID.randomUUID().toString();
        String hmacBase64 = Base64.getEncoder().encodeToString(hmacSha256(salt + ":" + otp));
        String storedValue = salt + ":" + hmacBase64;

        try {
            long ttlSeconds = Duration.ofMinutes(OTP_TTL_MINUTES).getSeconds();
            stringRedisTemplate.executePipelined(
                    createOtpStorageOperations(codeKey, ttlSeconds, storedValue, attemptsKey)
            );

            emailSender.send(
                    normalizedEmail,
                    "ChatApp - Your Verification Code",
                    "Your ChatApp verification code is: " + otp + "\n\n" +
                            "This code will expire in " + OTP_TTL_MINUTES + " minutes.\n" +
                            "If you did not request this code, please ignore this email.\n" +
                            "Never share this code with anyone."
            );
        } catch (Exception e) {
            stringRedisTemplate.delete(List.of(codeKey, attemptsKey));
            Long remainingResends = stringRedisTemplate.opsForValue().decrement(resendKey);
            if (remainingResends != null && remainingResends <= 0L) {
                stringRedisTemplate.delete(resendKey);
            }
            throw new RuntimeException("Failed to deliver OTP. Please try again later.", e);
        }
    }

    public boolean verifyOtp(String email, String inputOtp) {
        if (hmacKeyBytes == null) {
            validateSecret();
        }
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        String codeKey = "otp:" + normalizedEmail + ":code";
        String attemptsKey = "otp:" + normalizedEmail + ":attempts";

        long fallbackTtlSeconds = Duration.ofMinutes(OTP_TTL_MINUTES).getSeconds();
        List<?> result = stringRedisTemplate.execute(
                VERIFY_ATTEMPT_SCRIPT,
                List.of(codeKey, attemptsKey),
                String.valueOf(MAX_VERIFY_ATTEMPTS),
                String.valueOf(fallbackTtlSeconds)
        );

        if (result == null || result.size() < 3) {
            throw new IllegalArgumentException("No active verification code found. Please request a new one.");
        }

        long status = toLong(result.get(0));
        if (status == -1L) {
            throw new IllegalArgumentException("No active verification code found. Please request a new one.");
        }
        if (status == 0L) {
            throw new IllegalArgumentException(
                    "Too many incorrect attempts. Your code has been invalidated. Please request a new one."
            );
        }

        String storedValue = String.valueOf(result.get(2));
        String[] parts = storedValue.split(":", 2);
        if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            stringRedisTemplate.delete(List.of(codeKey, attemptsKey));
            throw new IllegalArgumentException("Invalid verification code state. Please request a new one.");
        }

        byte[] expectedHmac;
        try {
            expectedHmac = Base64.getDecoder().decode(parts[1]);
        } catch (IllegalArgumentException ex) {
            stringRedisTemplate.delete(List.of(codeKey, attemptsKey));
            throw new IllegalArgumentException("Invalid verification code state. Please request a new one.");
        }

        String sanitizedOtp = inputOtp == null ? "" : inputOtp.trim();
        byte[] actualHmac = hmacSha256(parts[0] + ":" + sanitizedOtp);

        if (!MessageDigest.isEqual(expectedHmac, actualHmac)) {
            long attempts = toLong(result.get(1));
            long remaining = Math.max(0L, MAX_VERIFY_ATTEMPTS - attempts);
            if (remaining == 0L) {
                stringRedisTemplate.delete(List.of(codeKey, attemptsKey));
                throw new IllegalArgumentException(
                        "Too many incorrect attempts. Your code has been invalidated. Please request a new one."
                );
            }
            throw new IllegalArgumentException(
                    "Incorrect verification code. " + remaining + " attempt(s) remaining."
            );
        }

        stringRedisTemplate.delete(List.of(codeKey, attemptsKey));
        return true;
    }

    private byte[] hmacSha256(String data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(hmacKeyBytes, HMAC_ALGORITHM));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("Failed to compute OTP HMAC", e);
        }
    }

    private String generate6DigitOtp() {
        return String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
    }

    private long toLong(Object val) {
        if (val instanceof Number n) {
            return n.longValue();
        }
        return Long.parseLong(String.valueOf(val));
    }

    private String buildWaitMessage(long timeLeftSeconds) {
        if (timeLeftSeconds <= 0) {
            return "a moment";
        }
        if (timeLeftSeconds < 60) {
            return timeLeftSeconds + " second(s)";
        }
        return ((timeLeftSeconds + 59) / 60) + " minute(s)";
    }

    private RedisCallback<Void> createOtpStorageOperations(
            String codeKey, long ttlSeconds, String storedValue, String attemptsKey) {
        return (RedisConnection connection) -> {
            RedisStringCommands stringCommands = connection.stringCommands();
            stringCommands.setEx(
                    codeKey.getBytes(StandardCharsets.UTF_8),
                    ttlSeconds,
                    storedValue.getBytes(StandardCharsets.UTF_8)
            );
            stringCommands.setEx(
                    attemptsKey.getBytes(StandardCharsets.UTF_8),
                    ttlSeconds,
                    "0".getBytes(StandardCharsets.UTF_8)
            );
            return null;
        };
    }
}
