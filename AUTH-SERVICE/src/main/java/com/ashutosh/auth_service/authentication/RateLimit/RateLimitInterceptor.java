package com.ashutosh.auth_service.authentication.RateLimit;

import com.ashutosh.auth_service.authentication.util.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.Collections;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimitInterceptor implements HandlerInterceptor {

    private final StringRedisTemplate stringRedisTemplate;

    @Value("${app.behind-cloudflare:false}")
    private boolean behindCloudflare;

    // Atomic Token Bucket using Redis server TIME and HSET.
    // Returns: {allowed (0/1), remaining_tokens, retry_after_ms}
    private static final RedisScript<List> RATE_LIMIT_SCRIPT = RedisScript.of(
            "local key = KEYS[1]\n" +
            "local window = tonumber(ARGV[1])\n" +
            "local max_tokens = tonumber(ARGV[2])\n" +
            "local time_res = redis.call('TIME')\n" +
            "local now = tonumber(time_res[1]) * 1000 + math.floor(tonumber(time_res[2]) / 1000)\n" +
            "local key_type = redis.call('TYPE', key)['ok']\n" +
            "if key_type ~= 'hash' and key_type ~= 'none' then\n" +
            "    redis.call('DEL', key)\n" +
            "end\n" +
            "local window_ms = window * 1000\n" +
            "local refill_rate = max_tokens / window_ms\n" +
            "local data = redis.call('HMGET', key, 'tokens', 'last_updated')\n" +
            "local tokens = tonumber(data[1])\n" +
            "local last_updated = tonumber(data[2])\n" +
            "if not tokens then\n" +
            "    tokens = max_tokens\n" +
            "    last_updated = now\n" +
            "else\n" +
            "    local elapsed = now - last_updated\n" +
            "    if elapsed > 0 then\n" +
            "        local refilled = elapsed * refill_rate\n" +
            "        tokens = math.min(max_tokens, tokens + refilled)\n" +
            "        last_updated = now\n" +
            "    end\n" +
            "end\n" +
            "if tokens >= 1 then\n" +
            "    tokens = tokens - 1\n" +
            "    redis.call('HSET', key, 'tokens', tokens, 'last_updated', last_updated)\n" +
            "    redis.call('EXPIRE', key, math.ceil(window) + 1)\n" +
            "    return {1, math.floor(tokens), 0}\n" +
            "else\n" +
            "    local wait_ms = math.ceil((1 - tokens) / refill_rate)\n" +
            "    return {0, 0, wait_ms}\n" +
            "end",
            List.class
    );

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (handler instanceof HandlerMethod handlerMethod) {
            RateLimit annotation = handlerMethod.getMethodAnnotation(RateLimit.class);

            if (annotation != null) {
                int maxRequests = annotation.requests();
                int windowSeconds = annotation.windowInSeconds();
                String prefix = annotation.keyPrefix().isBlank()
                        ? handlerMethod.getMethod().getName()
                        : annotation.keyPrefix();

                String clientKey = resolveClientKey(request);
                String bucketKey = "rl:tb:" + prefix + ":" + clientKey;

                try {
                    List<?> result = stringRedisTemplate.execute(
                            RATE_LIMIT_SCRIPT,
                            Collections.singletonList(bucketKey),
                            String.valueOf(windowSeconds),
                            String.valueOf(maxRequests)
                    );

                    if (result == null || result.size() < 3) {
                        log.error("Invalid response from rate limit Lua script for key: {}", bucketKey);
                        return true;
                    }

                    boolean allowed = toLong(result.get(0)) == 1L;
                    long remaining = toLong(result.get(1));
                    long retryAfterMs = toLong(result.get(2));

                    response.setHeader("X-RateLimit-Limit", String.valueOf(maxRequests));

                    if (allowed) {
                        response.setHeader("X-RateLimit-Remaining", String.valueOf(remaining));
                        return true;
                    }

                    long waitSeconds = Math.max(1L, (long) Math.ceil(retryAfterMs / 1000.0));
                    log.warn("Rate limit exceeded for action [{}] on key: {}. Blocked for {} seconds.",
                            prefix, bucketKey, waitSeconds);

                    response.setHeader("X-RateLimit-Remaining", "0");
                    response.setHeader("Retry-After", String.valueOf(waitSeconds));
                    rejectWithJson(response, prefix, waitSeconds);
                    return false;
                } catch (Exception e) {
                    log.error("Error executing rate limit check in Redis for key: {}", bucketKey, e);
                    return true;
                }
            }
        }
        return true;
    }

    private String resolveClientKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() != null) {
            String principal = auth.getName();
            if (principal != null && !principal.isBlank() && !"anonymousUser".equals(principal)) {
                return "user:" + principal;
            }
        }

        return "ip:" + ClientIpResolver.resolve(request, behindCloudflare);
    }

    private long toLong(Object val) {
        if (val instanceof Number n) {
            return n.longValue();
        }
        return Long.parseLong(String.valueOf(val));
    }

    private void rejectWithJson(HttpServletResponse response, String action, long retryAfterSeconds)
            throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");

        String body = String.format(
                "{\"error\":\"RATE_LIMITED\"," +
                        "\"message\":\"Too many %s attempts. Try again in %d seconds.\"," +
                        "\"retryAfterSeconds\":%d}",
                action, retryAfterSeconds, retryAfterSeconds);

        try (PrintWriter writer = response.getWriter()) {
            writer.write(body);
        }
    }
}
