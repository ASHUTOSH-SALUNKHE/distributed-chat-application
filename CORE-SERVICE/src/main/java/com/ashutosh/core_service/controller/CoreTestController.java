package com.ashutosh.core_service.controller;

import com.ashutosh.core_service.dto.ApiResponse;
import com.ashutosh.core_service.security.UserContext;
import com.ashutosh.core_service.security.UserPrincipal;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/core")
public class CoreTestController {

    /**
     * Test endpoint to verify that:
     * 1. The client authenticated via API Gateway with a valid JWT token.
     * 2. The API Gateway forwarded the request with internal security verification.
     * 3. The CORE-SERVICE received the authenticated user context.
     */
    @GetMapping("/test")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getCoreTest() {
        UserPrincipal user = UserContext.get();
        log.info("[CORE-SERVICE] Test endpoint accessed by user: {}", user != null ? user.getEmail() : "anonymous");

        Map<String, Object> data = new HashMap<>();
        data.put("service", "CORE-SERVICE");
        data.put("authenticatedUser", user);
        data.put("status", "ACTIVE");
        data.put("futureModule", "WhatsApp/Chat Messaging Engine (one-on-one, group chats, websockets)");

        return ResponseEntity.ok(ApiResponse.success(
                "Core service test endpoint executed successfully! Routed and authenticated via API Gateway.",
                data
        ));
    }

    /**
     * Endpoint to check the current user's authenticated session details.
     */
    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UserPrincipal>> getCurrentUser() {
        UserPrincipal user = UserContext.get();
        return ResponseEntity.ok(ApiResponse.success(
                "Current authenticated user context retrieved successfully",
                user
        ));
    }
}
