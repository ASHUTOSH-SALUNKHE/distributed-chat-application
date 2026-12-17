package com.ashutosh.api_gateway.config;

import com.ashutosh.api_gateway.security.GatewayAuthFilter;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

/**
 * Rate limiter key resolution strategy prioritizing authenticated user IDs
 * and falling back to client IP addresses for unauthenticated endpoints.
 */
@Configuration
public class RateLimiterConfig {

    @Bean
    @Primary
    public KeyResolver userOrIpKeyResolver() {
        return exchange -> {
            String userId = exchange.getRequest().getHeaders().getFirst(GatewayAuthFilter.HEADER_USER_ID);
            if (userId != null && !userId.isBlank()) {
                return Mono.just("user:" + userId);
            }
            InetSocketAddress remoteAddress = exchange.getRequest().getRemoteAddress();
            if (remoteAddress != null && remoteAddress.getAddress() != null) {
                return Mono.just("ip:" + remoteAddress.getAddress().getHostAddress());
            }
            if (remoteAddress != null && remoteAddress.getHostString() != null) {
                return Mono.just("ip:" + remoteAddress.getHostString());
            }
            return Mono.just("ip:unknown");
        };
    }
}
