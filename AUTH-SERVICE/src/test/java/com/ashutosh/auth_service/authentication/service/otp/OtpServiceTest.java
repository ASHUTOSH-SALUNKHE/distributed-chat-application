package com.ashutosh.auth_service.authentication.service.otp;

import com.ashutosh.auth_service.authentication.service.emailSender.EmailSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisStringCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OtpServiceTest {

    private static final String TEST_HMAC_SECRET = "test-otp-hmac-secret-at-least-32-bytes-long!";

    @Mock
    private StringRedisTemplate stringRedisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private EmailSender emailSender;

    private OtpService otpService;

    @BeforeEach
    void setUp() {
        lenient().when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        otpService = new OtpService(stringRedisTemplate, emailSender, TEST_HMAC_SECRET);
        otpService.validateSecret();
    }

    @Test
    void testValidateSecretRejectsBlankOrShort() {
        OtpService blank = new OtpService(stringRedisTemplate, emailSender, "  ");
        assertThrows(IllegalStateException.class, blank::validateSecret);

        OtpService tooShort = new OtpService(stringRedisTemplate, emailSender, "too-short-secret");
        assertThrows(IllegalStateException.class, tooShort::validateSecret);
    }

    @Test
    void testSendOtpAndVerifySuccessWithRealHmac() {
        Map<String, String> redisKV = new HashMap<>();

        when(stringRedisTemplate.execute(any(RedisScript.class), eq(List.of("otp:user@example.com:resends")), any(), any()))
                .thenReturn(List.of(1L, 1L));

        when(stringRedisTemplate.executePipelined(any(RedisCallback.class))).thenAnswer(inv -> {
            RedisCallback<?> cb = inv.getArgument(0);
            RedisConnection conn = mock(RedisConnection.class);
            RedisStringCommands strCmds = mock(RedisStringCommands.class);
            when(conn.stringCommands()).thenReturn(strCmds);
            when(strCmds.setEx(any(byte[].class), anyLong(), any(byte[].class)))
                    .thenAnswer(setInv -> {
                        String k = new String(setInv.getArgument(0), StandardCharsets.UTF_8);
                        String v = new String(setInv.getArgument(2), StandardCharsets.UTF_8);
                        redisKV.put(k, v);
                        return true;
                    });
            cb.doInRedis(conn);
            return List.of();
        });

        otpService.sendOtp(" User@Example.com ");

        ArgumentCaptor<String> subjectCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailSender).send(eq("user@example.com"), subjectCaptor.capture(), bodyCaptor.capture());

        assertEquals("ChatApp - Your Verification Code", subjectCaptor.getValue());
        assertFalse(bodyCaptor.getValue().contains("NitroX"));
        assertFalse(bodyCaptor.getValue().contains("Solar"));

        Matcher matcher = Pattern.compile("(\\d{6})").matcher(bodyCaptor.getValue());
        assertTrue(matcher.find());
        String sentOtp = matcher.group(1);

        String storedValue = redisKV.get("otp:user@example.com:code");
        assertNotNull(storedValue);
        assertFalse(storedValue.contains(sentOtp));
        assertEquals(2, storedValue.split(":", 2).length);

        when(stringRedisTemplate.execute(
                any(RedisScript.class),
                eq(List.of("otp:user@example.com:code", "otp:user@example.com:attempts")),
                any(),
                any()))
                .thenReturn(List.of(1L, 1L, storedValue));

        assertTrue(otpService.verifyOtp("USER@example.com", sentOtp));
        verify(stringRedisTemplate).delete(List.of("otp:user@example.com:code", "otp:user@example.com:attempts"));
    }

    @Test
    void testSendOtpDecrementsResendKeyOnEmailFailureInsteadOfDeleting() {
        when(stringRedisTemplate.execute(any(RedisScript.class), eq(List.of("otp:user@example.com:resends")), any(), any()))
                .thenReturn(List.of(1L, 2L));
        when(stringRedisTemplate.executePipelined(any(RedisCallback.class))).thenReturn(List.of());
        doThrow(new RuntimeException("SMTP down")).when(emailSender).send(anyString(), anyString(), anyString());
        when(valueOperations.decrement("otp:user@example.com:resends")).thenReturn(1L);

        assertThrows(RuntimeException.class, () -> otpService.sendOtp("user@example.com"));

        verify(stringRedisTemplate).delete(List.of("otp:user@example.com:code", "otp:user@example.com:attempts"));
        verify(valueOperations).decrement("otp:user@example.com:resends");
        verify(stringRedisTemplate, never()).delete("otp:user@example.com:resends");
    }

    @Test
    void testSendOtpDeletesResendKeyWhenDecrementReachesZero() {
        when(stringRedisTemplate.execute(any(RedisScript.class), eq(List.of("otp:user@example.com:resends")), any(), any()))
                .thenReturn(List.of(1L, 1L));
        when(stringRedisTemplate.executePipelined(any(RedisCallback.class))).thenReturn(List.of());
        doThrow(new RuntimeException("SMTP down")).when(emailSender).send(anyString(), anyString(), anyString());
        when(valueOperations.decrement("otp:user@example.com:resends")).thenReturn(0L);

        assertThrows(RuntimeException.class, () -> otpService.sendOtp("user@example.com"));

        verify(valueOperations).decrement("otp:user@example.com:resends");
        verify(stringRedisTemplate).delete("otp:user@example.com:resends");
    }

    @Test
    void testSendOtpResendLimitReached() {
        when(stringRedisTemplate.execute(any(RedisScript.class), eq(List.of("otp:user@example.com:resends")), any(), any()))
                .thenReturn(List.of(0L, 120L));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> otpService.sendOtp("user@example.com"));
        assertTrue(ex.getMessage().contains("Maximum resend limit reached"));
        verifyNoInteractions(emailSender);
    }

    @Test
    void testVerifyOtpWrongCodeAndMaxAttempts() {
        when(stringRedisTemplate.execute(
                any(RedisScript.class),
                eq(List.of("otp:user@example.com:code", "otp:user@example.com:attempts")),
                any(),
                any()))
                .thenReturn(List.of(1L, 4L, "salt123:dGhpc2lzbm90dmFsaWRoZWFkZXI="));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> otpService.verifyOtp("user@example.com", "000000"));
        assertTrue(ex.getMessage().contains("1 attempt(s) remaining"));

        // 5th failed attempt wipes keys and never shows negative remaining attempts
        when(stringRedisTemplate.execute(
                any(RedisScript.class),
                eq(List.of("otp:user@example.com:code", "otp:user@example.com:attempts")),
                any(),
                any()))
                .thenReturn(List.of(1L, 5L, "salt123:dGhpc2lzbm90dmFsaWRoZWFkZXI="));

        IllegalArgumentException maxEx = assertThrows(IllegalArgumentException.class,
                () -> otpService.verifyOtp("user@example.com", "000000"));
        assertTrue(maxEx.getMessage().contains("Too many incorrect attempts"));
        verify(stringRedisTemplate).delete(List.of("otp:user@example.com:code", "otp:user@example.com:attempts"));
    }

    @Test
    void testVerifyOtpRejectsMalformedStoredFormat() {
        when(stringRedisTemplate.execute(
                any(RedisScript.class),
                eq(List.of("otp:user@example.com:code", "otp:user@example.com:attempts")),
                any(),
                any()))
                .thenReturn(List.of(1L, 1L, "malformed-without-colon"));

        assertThrows(IllegalArgumentException.class, () -> otpService.verifyOtp("user@example.com", "123456"));
        verify(stringRedisTemplate).delete(List.of("otp:user@example.com:code", "otp:user@example.com:attempts"));
    }

    @Test
    void testVerifyOtpNoActiveCode() {
        when(stringRedisTemplate.execute(
                any(RedisScript.class),
                eq(List.of("otp:user@example.com:code", "otp:user@example.com:attempts")),
                any(),
                any()))
                .thenReturn(List.of(-1L, 0L, ""));

        assertThrows(IllegalArgumentException.class, () -> otpService.verifyOtp("user@example.com", "123456"));
    }
}
