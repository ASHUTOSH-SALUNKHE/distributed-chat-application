package com.ashutosh.auth_service.authentication.controller;

import com.ashutosh.auth_service.authentication.RateLimit.RateLimit;
import com.ashutosh.auth_service.authentication.dto.*;
import com.ashutosh.auth_service.authentication.exception.CaptchaServiceUnavailableException;
import com.ashutosh.auth_service.authentication.exception.CaptchaVerificationException;
import com.ashutosh.auth_service.authentication.service.auth.AuthService;
import com.ashutosh.auth_service.authentication.service.auth.HelperMethods;
import com.ashutosh.auth_service.authentication.service.captcha.CaptchaService;
import com.ashutosh.auth_service.authentication.service.jwt.TokenService;
import com.ashutosh.auth_service.authentication.util.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/auth")
public class AuthController {

    private final CaptchaService captchaService;
    private final AuthService authService;
    private final HelperMethods helperMethods;
    private final TokenService tokenService;

    @Value("${app.behind-cloudflare:false}")
    private boolean behindCloudflare;

    @RateLimit(requests = 10, windowInSeconds = 400, keyPrefix = "captcha")
    @PostMapping("/captcha/verify")
    public ResponseEntity<?> verifyCaptcha(HttpServletRequest request, @RequestBody Map<String, String> body) {
        String captchaToken = body != null ? body.get("captchaToken") : null;

        if (captchaToken == null || captchaToken.isBlank()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "message", "Missing captcha token",
                    "error", "CAPTCHA_TOKEN_REQUIRED"));
        }

        if (captchaToken.length() > 2048) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of(
                    "message", "Invalid captcha token",
                    "error", "CAPTCHA_TOKEN_INVALID"));
        }

        String clientIp = ClientIpResolver.resolve(request, behindCloudflare);
        try {
            String authToken = captchaService.verifyAndGenerateToken(captchaToken, clientIp);
            return ResponseEntity.ok(Map.of(
                    "status", "CAPTCHA_OK",
                    "registrationToken", authToken));
        } catch (CaptchaVerificationException e) {
            log.warn("Captcha verification failed: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                    "message", "CAPTCHA verification failed",
                    "error", "CAPTCHA_FAILED"));
        } catch (CaptchaServiceUnavailableException e) {
            log.error("Captcha verification service unavailable", e);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                    "message", "Captcha service unavailable, try again",
                    "error", "CAPTCHA_SERVICE_ERROR"));
        }
    }

    @RateLimit(requests = 10, windowInSeconds = 300, keyPrefix = "registration")
    @PostMapping("/register")
    public ResponseEntity<?> registerUser(@Valid @RequestBody RegisterUserDto registerUserDto) {
        authService.registerUser(registerUserDto);

        return ResponseEntity.ok(Map.of(
                "message", "An OTP verification code has been sent to your email.",
                "status", "OK"));
    }

    @RateLimit(requests = 5, windowInSeconds = 300, keyPrefix = "verify-otp")
    @PostMapping("/verify-otp")
    public ResponseEntity<?> verifyOtp(@Valid @RequestBody OtpVerifyRequestDto otpVerifyRequestDto) {
        authService.verifyRegisterOtp(otpVerifyRequestDto);
        return ResponseEntity.ok(Map.of(
                "message", "OTP verification successful.",
                "status", "OK"));
    }

    @RateLimit(requests = 6, windowInSeconds = 300, keyPrefix = "resend-otp")
    @PostMapping("/resend-otp")
    public ResponseEntity<?> resendOtp(@Valid @RequestBody ResendOtpRequestDto request) {
        authService.resendOtp(request.getEmail());
        return ResponseEntity.ok(Map.of(
                "message", "A new OTP verification code has been sent to your email.",
                "status", "OK"));
    }

    @RateLimit(requests = 5, windowInSeconds = 300, keyPrefix = "login")
    @PostMapping("/login")
    public ResponseEntity<?> login(
            @Valid @RequestBody LoginUserDto request,
            HttpServletResponse response) {
        authService.loginUser(request);

        String normalizedEmail = request.getEmail().trim().toLowerCase(Locale.ROOT);
        UUID userId = helperMethods.getUserId(normalizedEmail);
        AuthTokenDto tokens = tokenService.issueTokens(normalizedEmail, userId, response);

        return ResponseEntity.ok(Map.of(
                "message", "Login successful.",
                "status", "OK",
                "accessToken", tokens.getAccessToken(),
                "userId", tokens.getUserId().toString()));
    }

    @RateLimit(requests = 3, windowInSeconds = 300, keyPrefix = "forgot-password")
    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgotPassword(@Valid @RequestBody ForgetPasswordDto request) {
        authService.forgotPassword(request);
        return ResponseEntity.ok(Map.of(
                "message", "A new OTP verification code has been sent to your email.",
                "status", "OK"));
    }

    @RateLimit(requests = 5, windowInSeconds = 300, keyPrefix = "forgot-password-verify")
    @PostMapping("/forgot-password/verify-otp")
    public ResponseEntity<?> forgotPasswordVerifyOtp(@Valid @RequestBody OtpVerifyRequestDto request) {
        authService.verifyForgetPasswordOtp(request);
        return ResponseEntity.ok(Map.of(
                "message", "Password has been reset successfully. Login Again !!!",
                "status", "OK"));
    }

    @RateLimit(requests = 5, windowInSeconds = 300, keyPrefix = "forgot-password-resend")
    @PostMapping("/forgot-password/resend-otp")
    public ResponseEntity<?> resendForgetPasswordOtp(@Valid @RequestBody ResendOtpRequestDto request) {
        authService.resendForgetPasswordOtp(request.getEmail());
        return ResponseEntity.ok(Map.of(
                "message", "A new OTP verification code has been sent to your email.",
                "status", "OK"));
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logout(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authHeader,
            @CookieValue(name = "refreshToken", required = false) String refreshToken,
            @CookieValue(name = "sessionId", required = false) String sessionId,
            HttpServletResponse response) {

        tokenService.blacklistAccessToken(authHeader);
        tokenService.clearTokens(refreshToken, sessionId, response);

        return ResponseEntity.ok(Map.of(
                "message", "Logged out successfully",
                "status", "OK"));
    }

    @RateLimit(requests = 10, windowInSeconds = 60, keyPrefix = "refresh")
    @PostMapping("/refresh")
    public ResponseEntity<?> refreshToken(
            @CookieValue(name = "refreshToken", required = false) String refreshToken,
            @CookieValue(name = "sessionId", required = false) String sessionId,
            HttpServletResponse response) {

        if (refreshToken == null || refreshToken.isBlank() || sessionId == null || sessionId.isBlank()) {
            tokenService.clearAuthCookies(response);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                    "message", "Refresh token or Session ID missing",
                    "error", "TOKEN_MISSING"));
        }

        try {
            AuthTokenDto tokens = tokenService.rotateRefreshToken(refreshToken, sessionId, response);
            return ResponseEntity.ok(Map.of(
                    "accessToken", tokens.getAccessToken(),
                    "userId", tokens.getUserId().toString()));
        } catch (SecurityException e) {
            log.warn("Token reuse detected during refresh: {}", e.getMessage());
            tokenService.clearAuthCookies(response);
            throw e;
        } catch (Exception e) {
            log.warn("Token refresh failed: {}", e.getMessage());
            tokenService.clearAuthCookies(response);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                    "message", "Token refresh failed",
                    "error", "TOKEN_REFRESH_FAILED"));
        }
    }
}
