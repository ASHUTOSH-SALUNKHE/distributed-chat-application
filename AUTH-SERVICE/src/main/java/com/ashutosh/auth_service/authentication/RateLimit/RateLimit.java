package com.ashutosh.auth_service.authentication.RateLimit;

import java.lang.annotation.*;

/**
 * Applies Bucket4j token-bucket rate limiting to a controller method.
 *
 * <p>
 * The key used for the Redis bucket is derived from the HTTP request:
 * <ul>
 * <li>If {@link #keyPrefix()} is left at the default value {@code "ip"}, the
 * client IP address is used (Cloudflare-aware).</li>
 * <li>Any other {@code keyPrefix} is combined with the client IP, which lets
 * different endpoints share distinct buckets even for the same client.</li>
 * </ul>
 *
 * <pre>{@code
 * // Allow 8 requests per 15-minute window (per IP)
 * &#64;RateLimit(requests = 8, windowInSeconds = 900)
 * &#64;PostMapping("/login")
 * public ResponseEntity<?> login(...) { ... }
 * }</pre>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RateLimit {

    /**
     * Maximum number of requests allowed within {@link #windowInSeconds()}.
     */
    int requests();

    /**
     * The rolling window duration in seconds.
     */
    int windowInSeconds();

    /**
     * Namespace prefix used to build the Redis key.
     * Defaults to the simple method name; override to share a bucket across
     * multiple controller methods or to name the action for readability.
     * Example: {@code "login"}, {@code "captcha"}, {@code "register"}.
     */
    String keyPrefix() default "";
}
