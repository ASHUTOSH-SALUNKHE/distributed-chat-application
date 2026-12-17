package com.ashutosh.auth_service.authentication.Filter;

import com.ashutosh.auth_service.authentication.service.jwt.JwtService;
import com.ashutosh.auth_service.authentication.service.jwt.TokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();
    private static final List<String> SKIP_PATHS = List.of(
            "/api/auth/login",
            "/api/auth/register",
            "/api/auth/verify-otp",
            "/api/auth/resend-otp",
            "/api/auth/refresh",
            "/api/auth/captcha/verify",
            "/api/auth/forgot-password",
            "/api/auth/forgot-password/**",
            "/actuator/**"
    );

    private final JwtService jwtService;
    private final TokenService tokenService;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = extractPath(request);
        for (String pattern : SKIP_PATHS) {
            if (PATH_MATCHER.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authHeader.substring(7).trim();
        if (token.isEmpty()) {
            writeUnauthorized(response, "INVALID_TOKEN", "Invalid access token.");
            return;
        }

        JwtService.AccessTokenValidationResult validationResult = jwtService.parseAndValidateAccessToken(token);
        if (validationResult == null
                || validationResult.status() != JwtService.TokenValidationResult.VALID
                || validationResult.claims() == null) {
            if (validationResult != null && validationResult.status() == JwtService.TokenValidationResult.EXPIRED) {
                writeUnauthorized(response, "TOKEN_EXPIRED", "Access token expired. Please refresh.");
            } else {
                writeUnauthorized(response, "INVALID_TOKEN", "Invalid access token.");
            }
            return;
        }

        JwtService.AccessTokenClaims claims = validationResult.claims();
        long issuedAtMillis = claims.issuedAt() != null ? claims.issuedAt().getTime() : 0L;
        if (tokenService.isTokenRevoked(claims.jti(), claims.userId(), issuedAtMillis)) {
            writeUnauthorized(response, "TOKEN_REVOKED", "Access token has been revoked.");
            return;
        }

        var authentication = new UsernamePasswordAuthenticationToken(
                claims.email(),
                null,
                List.of(new SimpleGrantedAuthority(claims.role()))
        );
        authentication.setDetails(claims.userId());

        SecurityContextHolder.getContext().setAuthentication(authentication);
        filterChain.doFilter(request, response);
    }

    private String extractPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }

    private void writeUnauthorized(HttpServletResponse response, String error, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(String.format("{\"error\":\"%s\",\"message\":\"%s\"}", error, message));
    }
}
