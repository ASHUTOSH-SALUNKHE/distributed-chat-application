package com.ashutosh.auth_service.authentication.controller;

import com.ashutosh.auth_service.authentication.Filter.JwtAuthenticationFilter;
import com.ashutosh.auth_service.authentication.RateLimit.RateLimitInterceptor;
import com.ashutosh.auth_service.authentication.config.JwtConfig;
import com.ashutosh.auth_service.authentication.config.SecurityConfig;
import com.ashutosh.auth_service.authentication.entity.User;
import com.ashutosh.auth_service.authentication.exception.GlobalExceptionHandler;
import com.ashutosh.auth_service.authentication.repository.UserRepository;
import com.ashutosh.auth_service.authentication.service.auth.CustomUserDetailsService;
import com.ashutosh.auth_service.authentication.service.jwt.JwtService;
import com.ashutosh.auth_service.authentication.service.jwt.TokenService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = UserController.class)
@Import({
        SecurityConfig.class,
        GlobalExceptionHandler.class,
        JwtAuthenticationFilter.class,
        JwtConfig.class,
        JwtService.class,
        RateLimitInterceptor.class
})
class UserControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private TokenService tokenService;
    @MockitoBean
    private UserRepository userRepository;
    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;
    @MockitoBean
    private StringRedisTemplate stringRedisTemplate;

    @Test
    void testUnauthenticatedRequestRejectedWith401() throws Exception {
        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("UNAUTHORIZED"));
    }

    @Test
    void testGetCurrentUserWithValidJwt() throws Exception {
        UUID userId = UUID.randomUUID();
        User alice = new User();
        alice.setId(userId);
        alice.setName("Alice");
        alice.setEmail("alice@chatapp.local");
        alice.setRole("ROLE_USER");
        alice.setIsActive(true);

        String accessToken = jwtService.generateAccessToken("alice@chatapp.local", userId, "ROLE_USER");
        when(tokenService.isTokenRevoked(anyString(), eq(userId), anyLong())).thenReturn(false);
        when(userRepository.findByIdAndIsActiveTrue(userId)).thenReturn(Optional.of(alice));

        mockMvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId.toString()))
                .andExpect(jsonPath("$.fullName").value("Alice"))
                .andExpect(jsonPath("$.email").value("alice@chatapp.local"))
                .andExpect(jsonPath("$.role").value("ROLE_USER"));
    }

    @Test
    void testRevokedAccessTokenRejectedWith401() throws Exception {
        UUID userId = UUID.randomUUID();
        String accessToken = jwtService.generateAccessToken("alice@chatapp.local", userId, "ROLE_USER");
        when(tokenService.isTokenRevoked(anyString(), eq(userId), anyLong())).thenReturn(true);

        mockMvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("TOKEN_REVOKED"));
    }

    @Test
    void testRefreshTokenRejectedAsBearerToken() throws Exception {
        String refreshToken = jwtService.generateRefreshToken("alice@chatapp.local");

        mockMvc.perform(get("/api/users/me")
                        .header("Authorization", "Bearer " + refreshToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("INVALID_TOKEN"));
    }

    @Test
    void testLookupAndSearchUsers() throws Exception {
        UUID callerId = UUID.randomUUID();
        UUID bobId = UUID.randomUUID();
        User bob = new User();
        bob.setId(bobId);
        bob.setName("Bob Smith");
        bob.setEmail("bob@chatapp.local");
        bob.setRole("ROLE_USER");
        bob.setIsActive(true);

        String token = jwtService.generateAccessToken("caller@chatapp.local", callerId, "ROLE_USER");
        when(tokenService.isTokenRevoked(anyString(), eq(callerId), anyLong())).thenReturn(false);
        when(userRepository.findByEmailIgnoreCaseAndIsActiveTrue("bob@chatapp.local")).thenReturn(Optional.of(bob));
        when(userRepository.findByEmailIgnoreCaseAndIsActiveTrue("missing@chatapp.local")).thenReturn(Optional.empty());
        when(userRepository.searchActiveUsers("bob", PageRequest.of(0, 20))).thenReturn(List.of(bob));

        mockMvc.perform(get("/api/users/lookup")
                        .param("email", "BOB@chatapp.local")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(bobId.toString()))
                .andExpect(jsonPath("$.fullName").value("Bob Smith"))
                .andExpect(jsonPath("$.email").value("bob@chatapp.local"));

        mockMvc.perform(get("/api/users/lookup")
                        .param("email", "missing@chatapp.local")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        mockMvc.perform(get("/api/users/search")
                        .param("q", "bob")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(bobId.toString()))
                .andExpect(jsonPath("$[0].fullName").value("Bob Smith"));
    }
}
