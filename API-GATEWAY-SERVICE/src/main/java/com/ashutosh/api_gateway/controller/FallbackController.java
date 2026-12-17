package com.ashutosh.api_gateway.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Reactive fallback endpoints invoked internally when Resilience4j Circuit Breaker opens or times out.
 * Logs root-cause failure details server-side and returns sanitized 503 responses to clients.
 */
@Slf4j
@RestController
@RequestMapping("/fallback")
public class FallbackController {

    @RequestMapping("/core")
    public Mono<ResponseEntity<Map<String, Object>>> coreFallback(ServerWebExchange exchange) {
        return buildFallbackResponse(
                exchange,
                "CORE-SERVICE",
                "CORE-SERVICE is temporarily unavailable. Please try again shortly."
        );
    }

    @RequestMapping("/auth")
    public Mono<ResponseEntity<Map<String, Object>>> authFallback(ServerWebExchange exchange) {
        return buildFallbackResponse(
                exchange,
                "AUTH-SERVICE",
                "AUTH-SERVICE is temporarily unavailable. Please try again shortly."
        );
    }

    @RequestMapping("/notifications")
    public Mono<ResponseEntity<Map<String, Object>>> notificationFallback(ServerWebExchange exchange) {
        return buildFallbackResponse(
                exchange,
                "NOTIFICATION-SERVICE",
                "NOTIFICATION-SERVICE is temporarily unavailable. Notifications will be processed asynchronously."
        );
    }

    private Mono<ResponseEntity<Map<String, Object>>> buildFallbackResponse(
            ServerWebExchange exchange,
            String serviceName,
            String sanitizedMessage) {

        Throwable executionException = exchange.getAttribute(ServerWebExchangeUtils.CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR);
        if (executionException != null) {
            Throwable rootCause = unwrapRootCause(executionException);
            log.warn("[FallbackController] Circuit breaker fallback triggered for service={}, path={}, causeClass={}, causeMessage={}",
                    serviceName,
                    exchange.getRequest().getPath().value(),
                    rootCause.getClass().getName(),
                    rootCause.getMessage());
        } else {
            log.warn("[FallbackController] Circuit breaker fallback triggered for service={}, path={} (no exception attribute)",
                    serviceName,
                    exchange.getRequest().getPath().value());
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("timestamp", Instant.now().toString());
        response.put("status", HttpStatus.SERVICE_UNAVAILABLE.value());
        response.put("error", HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase());
        response.put("service", serviceName);
        response.put("message", sanitizedMessage);
        return Mono.just(ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(response));
    }

    private Throwable unwrapRootCause(Throwable throwable) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Throwable current = throwable;
        while (current.getCause() != null && visited.add(current)) {
            current = current.getCause();
        }
        return current;
    }
}
