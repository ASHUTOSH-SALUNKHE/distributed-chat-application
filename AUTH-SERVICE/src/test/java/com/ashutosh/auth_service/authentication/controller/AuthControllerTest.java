package com.ashutosh.auth_service.authentication.controller;

import com.ashutosh.auth_service.authentication.Filter.JwtAuthenticationFilter;
import com.ashutosh.auth_service.authentication.RateLimit.RateLimitInterceptor;
import com.ashutosh.auth_service.authentication.config.SecurityConfig;
import com.ashutosh.auth_service.authentication.dto.AuthTokenDto;
import com.ashutosh.auth_service.authentication.dto.LoginUserDto;
import com.ashutosh.auth_service.authentication.dto.RegisterUserDto;
import com.ashutosh.auth_service.authentication.exception.CaptchaServiceUnavailableException;
import com.ashutosh.auth_service.authentication.exception.CaptchaVerificationException;
import com.ashutosh.auth_service.authentication.exception.GlobalExceptionHandler;
import com.ashutosh.auth_service.authentication.service.auth.AuthService;
import com.ashutosh.auth_service.authentication.service.auth.CustomUserDetailsService;
import com.ashutosh.auth_service.authentication.service.auth.HelperMethods;
import com.ashutosh.auth_service.authentication.service.captcha.CaptchaService;
import com.ashutosh.auth_service.authentication.service.jwt.JwtService;
import com.ashutosh.auth_service.authentication.service.jwt.TokenService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = AuthController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class, JwtAuthenticationFilter.class, RateLimitInterceptor.class})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private CaptchaService captchaService;
    @MockitoBean
    private AuthService authService;
    @MockitoBean
    private HelperMethods helperMethods;
    @MockitoBean
    private TokenService tokenService;
    @MockitoBean
    private JwtService jwtService;
    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;
    @MockitoBean
    private StringRedisTemplate stringRedisTemplate;

    @BeforeEach
    void setUpRateLimiterMock() {
        when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), any(), any()))
                .thenReturn(List.of(1L, 9L, 0L));
    }

    @Test
    void testVerifyCaptchaStatuses() throws Exception {
        when(captchaService.verifyAndGenerateToken(eq("good-token"), anyString())).thenReturn("reg-123");
        mockMvc.perform(post("/api/auth/captcha/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"captchaToken\":\"good-token\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTCHA_OK"))
                .andExpect(jsonPath("$.registrationToken").value("reg-123"));

        when(captchaService.verifyAndGenerateToken(eq("bad-token"), anyString()))
                .thenThrow(new CaptchaVerificationException("CAPTCHA_FAILED"));
        mockMvc.perform(post("/api/auth/captcha/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"captchaToken\":\"bad-token\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("CAPTCHA_FAILED"));

        when(captchaService.verifyAndGenerateToken(eq("down-token"), anyString()))
                .thenThrow(new CaptchaServiceUnavailableException("Turnstile down"));
        mockMvc.perform(post("/api/auth/captcha/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"captchaToken\":\"down-token\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("CAPTCHA_SERVICE_ERROR"));

        mockMvc.perform(post("/api/auth/captcha/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("CAPTCHA_TOKEN_REQUIRED"));
    }

    @Test
    void testRegisterValidationRejectsWeakPassword() throws Exception {
        RegisterUserDto dto = new RegisterUserDto();
        dto.setFullName("Alice");
        dto.setEmail("alice@example.com");
        dto.setPassword("weakpass");
        dto.setRegistrationToken("reg-token");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
    }

    @Test
    void testResendOtpValidationAndSuccess() throws Exception {
        mockMvc.perform(post("/api/auth/resend-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));

        mockMvc.perform(post("/api/auth/resend-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"));

        verify(authService).resendOtp("alice@example.com");
    }

    @Test
    void testLoginNormalizesEmailAndReturnsUserIdString() throws Exception {
        LoginUserDto dto = new LoginUserDto();
        dto.setEmail("Alice@Example.com");
        dto.setPassword("short"); // allowed on login (no min-8 constraint)
        dto.setRegistrationToken("reg-token");

        UUID userId = UUID.randomUUID();
        when(helperMethods.getUserId("alice@example.com")).thenReturn(userId);
        when(tokenService.issueTokens(eq("alice@example.com"), eq(userId), any()))
                .thenReturn(new AuthTokenDto("access-jwt", userId));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access-jwt"))
                .andExpect(jsonPath("$.userId").value(userId.toString()));
    }

    @Test
    void testLogoutBlacklistsAccessTokenAndClearsSession() throws Exception {
        UUID userId = UUID.randomUUID();
        when(jwtService.parseAndValidateAccessToken("valid-jwt")).thenReturn(
                new JwtService.AccessTokenValidationResult(
                        JwtService.TokenValidationResult.VALID,
                        new JwtService.AccessTokenClaims(
                                "jti-1",
                                "alice@example.com",
                                userId,
                                "ROLE_USER",
                                new java.util.Date(),
                                new java.util.Date(System.currentTimeMillis() + 60_000)
                        )
                )
        );
        when(tokenService.isTokenRevoked(eq("jti-1"), eq(userId), anyLong())).thenReturn(false);

        mockMvc.perform(post("/api/auth/logout")
                        .header("Authorization", "Bearer valid-jwt")
                        .cookie(new Cookie("refreshToken", "rt-1"), new Cookie("sessionId", "s-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"));

        verify(tokenService).blacklistAccessToken("Bearer valid-jwt");
        verify(tokenService).clearTokens(eq("rt-1"), eq("s-1"), any());
    }

    @Test
    void testRefreshSuccessUnauthorizedAndReuseForbidden() throws Exception {
        UUID userId = UUID.randomUUID();
        when(tokenService.rotateRefreshToken(eq("rt-good"), eq("s-good"), any()))
                .thenReturn(new AuthTokenDto("new-access", userId));

        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie("refreshToken", "rt-good"), new Cookie("sessionId", "s-good")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("new-access"))
                .andExpect(jsonPath("$.userId").value(userId.toString()));

        when(tokenService.rotateRefreshToken(eq("rt-bad"), eq("s-bad"), any()))
                .thenThrow(new RuntimeException("Token refresh failed"));

        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie("refreshToken", "rt-bad"), new Cookie("sessionId", "s-bad")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("TOKEN_REFRESH_FAILED"));
        verify(tokenService, atLeastOnce()).clearAuthCookies(any());

        when(tokenService.rotateRefreshToken(eq("rt-reused"), eq("s-reused"), any()))
                .thenThrow(new SecurityException("Token reuse detected"));

        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie("refreshToken", "rt-reused"), new Cookie("sessionId", "s-reused")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("FORBIDDEN"));
    }

    @Test
    void testGlobalExceptionMappingsAndSanitized500() throws Exception {
        LoginUserDto login = new LoginUserDto();
        login.setEmail("alice@example.com");
        login.setPassword("pass");
        login.setRegistrationToken("tok");

        doThrow(new DisabledException("Account disabled"))
                .when(authService).loginUser(any(LoginUserDto.class));
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(login)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("ACCOUNT_DISABLED"));

        doThrow(new BadCredentialsException("Bad creds"))
                .when(authService).loginUser(any(LoginUserDto.class));
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(login)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("INVALID_CREDENTIALS"));

        doThrow(new DataIntegrityViolationException("duplicate key uk_users_email_lower"))
                .when(authService).verifyRegisterOtp(any());
        mockMvc.perform(post("/api/auth/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\",\"otp\":\"123456\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_REQUEST_BODY"));

        doThrow(new RuntimeException("SENSITIVE_DB_SECRET_DETAIL"))
                .when(authService).loginUser(any(LoginUserDto.class));
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(login)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("INTERNAL_SERVER_ERROR"))
                .andExpect(content().string(not(containsString("SENSITIVE_DB_SECRET_DETAIL"))));
    }
}
