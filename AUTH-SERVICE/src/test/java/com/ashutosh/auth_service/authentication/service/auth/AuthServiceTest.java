package com.ashutosh.auth_service.authentication.service.auth;

import com.ashutosh.auth_service.authentication.Mapper.UserMapper;
import com.ashutosh.auth_service.authentication.dto.ForgetPasswordDto;
import com.ashutosh.auth_service.authentication.dto.LoginUserDto;
import com.ashutosh.auth_service.authentication.dto.OtpVerifyRequestDto;
import com.ashutosh.auth_service.authentication.dto.PendingRegistrationDto;
import com.ashutosh.auth_service.authentication.dto.RegisterUserDto;
import com.ashutosh.auth_service.authentication.entity.User;
import com.ashutosh.auth_service.authentication.exception.CaptchaTokenException;
import com.ashutosh.auth_service.authentication.repository.UserRepository;
import com.ashutosh.auth_service.authentication.service.jwt.TokenService;
import com.ashutosh.auth_service.authentication.service.otp.OtpService;
import com.ashutosh.auth_service.authentication.util.HashUtil;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private UserRepository userRepository;
    @Mock
    private OtpService otpService;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private UserMapper userMapper;
    @Mock
    private AuthenticationManager authenticationManager;
    @Mock
    private TokenService tokenService;

    private ObjectMapper objectMapper;
    private SimpleMeterRegistry meterRegistry;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        meterRegistry = new SimpleMeterRegistry();
        lenient().when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);

        authService = new AuthService(
                stringRedisTemplate,
                userRepository,
                otpService,
                passwordEncoder,
                objectMapper,
                userMapper,
                authenticationManager,
                tokenService,
                meterRegistry
        );
    }

    @Test
    void testRegisterUser_SuccessAndAtomicTokenConsume() {
        RegisterUserDto dto = new RegisterUserDto();
        dto.setFullName("John Doe");
        dto.setEmail("  John@Example.com ");
        dto.setPassword("Secret123!");
        dto.setRegistrationToken("valid-reg-token");

        when(valueOperations.getAndDelete("registration_token:valid-reg-token")).thenReturn("Verified");
        when(userRepository.existsByEmailIgnoreCase("john@example.com")).thenReturn(false);
        when(stringRedisTemplate.hasKey(anyString())).thenReturn(false);
        when(passwordEncoder.encode("Secret123!")).thenReturn("hashedPassword");

        assertDoesNotThrow(() -> authService.registerUser(dto));

        verify(valueOperations).getAndDelete("registration_token:valid-reg-token");
        verify(otpService, times(1)).sendOtp("john@example.com");
    }

    @Test
    void testRegisterUser_InvalidCaptchaToken_ThrowsException() {
        RegisterUserDto dto = new RegisterUserDto();
        dto.setEmail("john@example.com");
        dto.setRegistrationToken("invalid-token");

        when(valueOperations.getAndDelete("registration_token:invalid-token")).thenReturn(null);

        assertThrows(CaptchaTokenException.class, () -> authService.registerUser(dto));
    }

    @Test
    void testRegisterUser_DuplicateEmail_ThrowsException() {
        RegisterUserDto dto = new RegisterUserDto();
        dto.setEmail("existing@example.com");
        dto.setRegistrationToken("valid-token");

        when(valueOperations.getAndDelete("registration_token:valid-token")).thenReturn("Verified");
        when(userRepository.existsByEmailIgnoreCase("existing@example.com")).thenReturn(true);

        assertThrows(IllegalArgumentException.class, () -> authService.registerUser(dto));
    }

    @Test
    void testVerifyRegisterOtp_SavesUserWithRoleAndIncrementsMetric() {
        OtpVerifyRequestDto dto = new OtpVerifyRequestDto();
        dto.setEmail("John@Example.com");
        dto.setOtp("123456");

        String hashedEmail = HashUtil.sha256("john@example.com");
        String pendingKey = "pending_registration:" + hashedEmail;
        String pendingJson = "{\"email\":\"john@example.com\",\"passwordHash\":\"hashed\",\"name\":\"John Doe\"}";

        when(valueOperations.get(pendingKey)).thenReturn(pendingJson);
        when(otpService.verifyOtp("john@example.com", "123456")).thenReturn(true);
        when(userRepository.existsByEmailIgnoreCase("john@example.com")).thenReturn(false);

        User mappedUser = new User();
        mappedUser.setName("John Doe");
        mappedUser.setEmail("john@example.com");
        mappedUser.setPasswordHash("hashed");
        when(userMapper.toUser(any(PendingRegistrationDto.class))).thenReturn(mappedUser);

        Map<String, Object> result = authService.verifyRegisterOtp(dto);

        assertEquals("REGISTER_SUCCESS", result.get("status"));
        assertEquals("ROLE_USER", mappedUser.getRole());
        assertTrue(mappedUser.getIsActive());
        verify(userRepository).save(mappedUser);
        verify(stringRedisTemplate).delete(pendingKey);
        assertEquals(1.0, meterRegistry.counter("auth.registrations.total").count());
    }

    @Test
    void testVerifyRegisterOtp_PendingExpiredDoesNotConsumeOtp() {
        OtpVerifyRequestDto dto = new OtpVerifyRequestDto();
        dto.setEmail("john@example.com");
        dto.setOtp("123456");

        String pendingKey = "pending_registration:" + HashUtil.sha256("john@example.com");
        when(valueOperations.get(pendingKey)).thenReturn(null);

        assertThrows(IllegalArgumentException.class, () -> authService.verifyRegisterOtp(dto));
        verifyNoInteractions(otpService);
    }

    @Test
    void testResendOtp_ExtendsPendingTtl() {
        String pendingKey = "pending_registration:" + HashUtil.sha256("john@example.com");
        when(stringRedisTemplate.hasKey(pendingKey)).thenReturn(true);

        authService.resendOtp("John@Example.com");

        verify(otpService).sendOtp("john@example.com");
        verify(stringRedisTemplate).expire(eq(pendingKey), any(Duration.class));
    }

    @Test
    void testLoginUser_Success() {
        LoginUserDto dto = new LoginUserDto();
        dto.setEmail(" John@Example.com ");
        dto.setPassword("Secret123!");
        dto.setRegistrationToken("valid-token");

        when(valueOperations.getAndDelete("registration_token:valid-token")).thenReturn("Verified");

        assertDoesNotThrow(() -> authService.loginUser(dto));

        verify(authenticationManager).authenticate(
                argThat(auth -> "john@example.com".equals(auth.getPrincipal())));
        assertEquals(1.0, meterRegistry.counter("auth.logins.success").count());
    }

    @Test
    void testLoginUser_BadCredentialsIncrementsFailureMetric() {
        LoginUserDto dto = new LoginUserDto();
        dto.setEmail("john@example.com");
        dto.setPassword("wrong");
        dto.setRegistrationToken("valid-token");

        when(valueOperations.getAndDelete("registration_token:valid-token")).thenReturn("Verified");
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenThrow(new BadCredentialsException("Bad credentials"));

        assertThrows(BadCredentialsException.class, () -> authService.loginUser(dto));
        assertEquals(1.0, meterRegistry.counter("auth.logins.failed").count());
    }

    @Test
    void testForgotPassword_SuccessAndPendingMessage() {
        ForgetPasswordDto dto = new ForgetPasswordDto();
        dto.setEmail("user@example.com");
        dto.setPassword("NewSecret123!");
        dto.setRegistrationToken("valid-token");

        when(valueOperations.getAndDelete("registration_token:valid-token")).thenReturn("Verified");
        when(userRepository.existsByEmailIgnoreCase("user@example.com")).thenReturn(true);
        when(stringRedisTemplate.hasKey(anyString())).thenReturn(false);
        when(passwordEncoder.encode("NewSecret123!")).thenReturn("hashedNewPassword");

        assertDoesNotThrow(() -> authService.forgotPassword(dto));
        verify(otpService).sendOtp("user@example.com");

        // Verify pending message says password reset, not registration
        when(valueOperations.getAndDelete("registration_token:valid-token-2")).thenReturn("Verified");
        dto.setRegistrationToken("valid-token-2");
        when(stringRedisTemplate.hasKey("pending_forgot_password:" + HashUtil.sha256("user@example.com")))
                .thenReturn(true);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> authService.forgotPassword(dto));
        assertTrue(ex.getMessage().contains("password reset"));
    }

    @Test
    void testVerifyForgetPasswordOtp_SuccessRevokesSessionsAndTokens() {
        OtpVerifyRequestDto dto = new OtpVerifyRequestDto();
        dto.setEmail("user@example.com");
        dto.setOtp("123456");

        String hashedEmail = HashUtil.sha256("user@example.com");
        String pendingKey = "pending_forgot_password:" + hashedEmail;

        when(valueOperations.get(pendingKey))
                .thenReturn("{\"email\":\"user@example.com\",\"passwordHash\":\"newHashed\"}");
        when(otpService.verifyOtp("user@example.com", "123456")).thenReturn(true);

        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        user.setEmail("user@example.com");
        user.setPasswordHash("oldHashed");

        when(userRepository.findByEmailIgnoreCase("user@example.com")).thenReturn(Optional.of(user));

        assertDoesNotThrow(() -> authService.verifyForgetPasswordOtp(dto));

        assertEquals("newHashed", user.getPasswordHash());
        verify(userRepository, never()).existsByEmailIgnoreCase(anyString());
        verify(userRepository).save(user);
        verify(tokenService).evictUserSessions(userId);
        verify(tokenService).revokeAllUserAccessTokens(userId);
        verify(stringRedisTemplate).delete(pendingKey);
        assertEquals(1.0, meterRegistry.counter("auth.password.resets.total").count());
    }

    @Test
    void testResendForgetPasswordOtp_ExtendsPendingTtl() {
        String pendingKey = "pending_forgot_password:" + HashUtil.sha256("user@example.com");
        when(stringRedisTemplate.hasKey(pendingKey)).thenReturn(true);

        authService.resendForgetPasswordOtp("USER@example.com");

        verify(otpService).sendOtp("user@example.com");
        verify(stringRedisTemplate).expire(eq(pendingKey), any(Duration.class));
    }
}
