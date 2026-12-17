package com.ashutosh.auth_service.authentication.service.auth;

import com.ashutosh.auth_service.authentication.Mapper.UserMapper;
import com.ashutosh.auth_service.authentication.dto.*;
import com.ashutosh.auth_service.authentication.entity.User;
import com.ashutosh.auth_service.authentication.exception.CaptchaTokenException;
import com.ashutosh.auth_service.authentication.repository.UserRepository;
import com.ashutosh.auth_service.authentication.service.jwt.TokenService;
import com.ashutosh.auth_service.authentication.service.otp.OtpService;
import com.ashutosh.auth_service.authentication.util.HashUtil;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.transaction.Transactional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;

import static com.ashutosh.auth_service.authentication.service.otp.OtpService.OTP_TTL_MINUTES;

@Service
public class AuthService {

    private final StringRedisTemplate stringRedisTemplate;
    private final UserRepository userRepository;
    private final OtpService otpService;
    private final PasswordEncoder passwordEncoder;
    private final ObjectMapper objectMapper;
    private final UserMapper userMapper;
    private final AuthenticationManager authenticationManager;
    private final TokenService tokenService;

    private final Counter registrationsCounter;
    private final Counter loginsSuccessCounter;
    private final Counter loginsFailedCounter;
    private final Counter passwordResetsCounter;

    public AuthService(
            StringRedisTemplate stringRedisTemplate,
            UserRepository userRepository,
            OtpService otpService,
            PasswordEncoder passwordEncoder,
            ObjectMapper objectMapper,
            UserMapper userMapper,
            AuthenticationManager authenticationManager,
            TokenService tokenService,
            MeterRegistry meterRegistry) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.userRepository = userRepository;
        this.otpService = otpService;
        this.passwordEncoder = passwordEncoder;
        this.objectMapper = objectMapper;
        this.userMapper = userMapper;
        this.authenticationManager = authenticationManager;
        this.tokenService = tokenService;

        this.registrationsCounter = Counter.builder("auth.registrations.total")
                .description("Total completed user registrations")
                .register(meterRegistry);
        this.loginsSuccessCounter = Counter.builder("auth.logins.success")
                .description("Total successful user logins")
                .register(meterRegistry);
        this.loginsFailedCounter = Counter.builder("auth.logins.failed")
                .description("Total failed user login attempts")
                .register(meterRegistry);
        this.passwordResetsCounter = Counter.builder("auth.password.resets.total")
                .description("Total completed password resets")
                .register(meterRegistry);
    }

    public void registerUser(RegisterUserDto registerUserDto) {
        consumeRegistrationToken(registerUserDto.getRegistrationToken());

        String normalizedEmail = normalizeEmail(registerUserDto.getEmail());

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new IllegalArgumentException("An account with this email already exists.");
        }

        String hashedEmail = HashUtil.sha256(normalizedEmail);
        String pendingKey = "pending_registration:" + hashedEmail;

        if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(pendingKey))) {
            throw new IllegalArgumentException(
                    "A registration request is already pending for this email. Please verify the OTP sent to your email.");
        }

        String pendingJson;
        try {
            pendingJson = objectMapper.writeValueAsString(
                    new PendingRegistrationDto(
                            normalizedEmail,
                            passwordEncoder.encode(registerUserDto.getPassword()),
                            registerUserDto.getFullName().trim()
                    )
            );
        } catch (JacksonException e) {
            throw new RuntimeException("Failed to prepare registration request.", e);
        }

        stringRedisTemplate.opsForValue()
                .set(pendingKey, pendingJson, Duration.ofMinutes(OTP_TTL_MINUTES + 1));

        try {
            otpService.sendOtp(normalizedEmail);
        } catch (Exception e) {
            stringRedisTemplate.delete(pendingKey);
            if (e instanceof IllegalArgumentException iae) {
                throw iae;
            }
            throw new RuntimeException("Failed to send verification email.", e);
        }
    }

    @Transactional
    public Map<String, Object> verifyRegisterOtp(OtpVerifyRequestDto request) {
        String normalizedEmail = normalizeEmail(request.getEmail());
        String hashedEmail = HashUtil.sha256(normalizedEmail);
        String pendingKey = "pending_registration:" + hashedEmail;

        String pendingJson = stringRedisTemplate.opsForValue().get(pendingKey);
        if (pendingJson == null) {
            throw new IllegalArgumentException("Registration session expired");
        }

        boolean isValid = otpService.verifyOtp(normalizedEmail, request.getOtp());
        if (!isValid) {
            throw new IllegalArgumentException("Invalid OTP");
        }

        try {
            PendingRegistrationDto pendingDto = objectMapper.readValue(pendingJson, PendingRegistrationDto.class);

            if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
                throw new IllegalArgumentException("An account with this email already exists.");
            }

            User user = userMapper.toUser(pendingDto);
            user.setEmail(normalizedEmail);
            user.setRole("ROLE_USER");
            user.setIsActive(true);
            user.setCreatedAt(Instant.now());
            user.setUpdatedAt(Instant.now());

            userRepository.save(user);

            runAfterCommit(() -> stringRedisTemplate.delete(pendingKey));
            registrationsCounter.increment();

            return Map.of("status", "REGISTER_SUCCESS");
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Failed to complete registration.", e);
        }
    }

    public void resendOtp(String email) {
        String normalizedEmail = normalizeEmail(email);
        String hashedEmail = HashUtil.sha256(normalizedEmail);
        String pendingKey = "pending_registration:" + hashedEmail;

        if (!Boolean.TRUE.equals(stringRedisTemplate.hasKey(pendingKey))) {
            throw new IllegalArgumentException("Registration session expired");
        }

        otpService.sendOtp(normalizedEmail);
        stringRedisTemplate.expire(pendingKey, Duration.ofMinutes(OTP_TTL_MINUTES + 1));
    }

    public void loginUser(LoginUserDto loginUserDto) {
        consumeRegistrationToken(loginUserDto.getRegistrationToken());

        String normalizedEmail = normalizeEmail(loginUserDto.getEmail());

        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(
                            normalizedEmail,
                            loginUserDto.getPassword()
                    )
            );
            loginsSuccessCounter.increment();
        } catch (AuthenticationException ex) {
            loginsFailedCounter.increment();
            throw ex;
        }
    }

    public void forgotPassword(ForgetPasswordDto forgetPasswordDto) {
        consumeRegistrationToken(forgetPasswordDto.getRegistrationToken());

        String normalizedEmail = normalizeEmail(forgetPasswordDto.getEmail());

        if (!userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new IllegalArgumentException("User not found");
        }

        String hashedEmail = HashUtil.sha256(normalizedEmail);
        String pendingKey = "pending_forgot_password:" + hashedEmail;

        if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(pendingKey))) {
            throw new IllegalArgumentException(
                    "A password reset request is already pending for this email. Please verify the OTP sent to your email.");
        }

        String pendingJson;
        try {
            pendingJson = objectMapper.writeValueAsString(
                    new PendingForgetPasswordDto(
                            normalizedEmail,
                            passwordEncoder.encode(forgetPasswordDto.getPassword())
                    )
            );
        } catch (JacksonException e) {
            throw new RuntimeException("Failed to prepare password reset request.", e);
        }

        stringRedisTemplate.opsForValue()
                .set(pendingKey, pendingJson, Duration.ofMinutes(OTP_TTL_MINUTES + 1));

        try {
            otpService.sendOtp(normalizedEmail);
        } catch (Exception e) {
            stringRedisTemplate.delete(pendingKey);
            if (e instanceof IllegalArgumentException iae) {
                throw iae;
            }
            throw new RuntimeException("Failed to send verification email.", e);
        }
    }

    @Transactional
    public void verifyForgetPasswordOtp(OtpVerifyRequestDto request) {
        String normalizedEmail = normalizeEmail(request.getEmail());
        String hashedEmail = HashUtil.sha256(normalizedEmail);
        String pendingKey = "pending_forgot_password:" + hashedEmail;

        String pendingJson = stringRedisTemplate.opsForValue().get(pendingKey);
        if (pendingJson == null) {
            throw new IllegalArgumentException("Password reset session expired");
        }

        boolean isValid = otpService.verifyOtp(normalizedEmail, request.getOtp());
        if (!isValid) {
            throw new IllegalArgumentException("Invalid OTP");
        }

        try {
            PendingForgetPasswordDto pendingDto = objectMapper.readValue(pendingJson, PendingForgetPasswordDto.class);

            User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                    .orElseThrow(() -> new IllegalArgumentException("User not found"));
            user.setPasswordHash(pendingDto.getPasswordHash());
            user.setUpdatedAt(Instant.now());

            userRepository.save(user);

            runAfterCommit(() -> {
                stringRedisTemplate.delete(pendingKey);
                tokenService.evictUserSessions(user.getId());
                tokenService.revokeAllUserAccessTokens(user.getId());
            });
            passwordResetsCounter.increment();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Failed to complete password reset.", e);
        }
    }

    public void resendForgetPasswordOtp(String email) {
        String normalizedEmail = normalizeEmail(email);
        String hashedEmail = HashUtil.sha256(normalizedEmail);
        String pendingKey = "pending_forgot_password:" + hashedEmail;

        if (!Boolean.TRUE.equals(stringRedisTemplate.hasKey(pendingKey))) {
            throw new IllegalArgumentException("Password reset session expired");
        }

        otpService.sendOtp(normalizedEmail);
        stringRedisTemplate.expire(pendingKey, Duration.ofMinutes(OTP_TTL_MINUTES + 1));
    }

    private void consumeRegistrationToken(String registrationToken) {
        if (registrationToken == null || registrationToken.isBlank()) {
            throw new CaptchaTokenException("C1-Please reload the page & Validate The Captcha Again.");
        }
        String redisKey = "registration_token:" + registrationToken;
        if (stringRedisTemplate.opsForValue().getAndDelete(redisKey) == null) {
            throw new CaptchaTokenException("C1-Please reload the page & Validate The Captcha Again.");
        }
    }

    private String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
