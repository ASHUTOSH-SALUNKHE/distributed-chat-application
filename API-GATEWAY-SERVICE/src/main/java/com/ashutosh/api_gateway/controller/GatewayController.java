package com.ashutosh.api_gateway.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Public gateway status endpoint returning service health metadata without disclosing internal ports.
 */
@RestController
public class GatewayController {

    @GetMapping("/api/gateway")
    public Mono<ResponseEntity<Map<String, Object>>> getGateway() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("service", "API-GATEWAY-SERVICE");
        body.put("status", "UP");
        body.put("timestamp", Instant.now().toString());
        return Mono.just(ResponseEntity.ok(body));
    }
}
