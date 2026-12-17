package com.ashutosh.auth_service.authentication.RateLimit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.method.HandlerMethod;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RateLimitInterceptorTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    static class DummyController {
        @RateLimit(requests = 5, windowInSeconds = 60, keyPrefix = "test-action")
        public void endpoint() {
        }
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void testAllowsRequestAndSanitizesSpoofedCloudflareHeader() throws Exception {
        RateLimitInterceptor interceptor = new RateLimitInterceptor(stringRedisTemplate);
        ReflectionTestUtils.setField(interceptor, "behindCloudflare", true);

        HandlerMethod handler = new HandlerMethod(new DummyController(), DummyController.class.getMethod("endpoint"));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.5");
        request.addHeader("CF-Connecting-IP", "evil:*injected"); // invalid IP must be ignored

        MockHttpServletResponse response = new MockHttpServletResponse();

        when(stringRedisTemplate.execute(any(RedisScript.class), eq(List.of("rl:tb:test-action:ip:10.0.0.5")),
                eq("60"), eq("5")))
                .thenReturn(List.of(1L, 4L, 0L));

        assertTrue(interceptor.preHandle(request, response, handler));
        assertEquals("5", response.getHeader("X-RateLimit-Limit"));
        assertEquals("4", response.getHeader("X-RateLimit-Remaining"));
    }

    @Test
    void testBlocksExceededBucketWith429AndHandlesNullPrincipalSafely() throws Exception {
        RateLimitInterceptor interceptor = new RateLimitInterceptor(stringRedisTemplate);

        // Authentication with null principal must not NPE
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(null, null, List.of())
        );

        HandlerMethod handler = new HandlerMethod(new DummyController(), DummyController.class.getMethod("endpoint"));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.168.1.10");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(stringRedisTemplate.execute(any(RedisScript.class), eq(List.of("rl:tb:test-action:ip:192.168.1.10")),
                eq("60"), eq("5")))
                .thenReturn(List.of(0L, 0L, 1500L));

        assertFalse(interceptor.preHandle(request, response, handler));
        assertEquals(429, response.getStatus());
        assertEquals("2", response.getHeader("Retry-After"));
        assertTrue(response.getContentAsString().contains("RATE_LIMITED"));
    }
}
