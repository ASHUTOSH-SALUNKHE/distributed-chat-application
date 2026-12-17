package com.ashutosh.core_service.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.WebSocketHandler;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class WebSocketHandshakeAuthInterceptorTest {

    private static final String SECRET = "dev-gateway-internal-secret-change-in-prod-2026";
    private WebSocketHandshakeAuthInterceptor interceptor;
    private WebSocketHandler wsHandler;

    @BeforeEach
    void setUp() {
        interceptor = new WebSocketHandshakeAuthInterceptor();
        ReflectionTestUtils.setField(interceptor, "expectedInternalSecret", SECRET);
        wsHandler = mock(WebSocketHandler.class);
    }

    @Test
    @DisplayName("Valid secret and user headers authenticate handshake and populate WS_USER_ATTRIBUTE")
    void validHandshakeSucceeds() {
        MockHttpServletRequest servletReq = new MockHttpServletRequest();
        servletReq.addHeader(InternalGatewayFilter.HEADER_INTERNAL_SECRET, SECRET);
        servletReq.addHeader(InternalGatewayFilter.HEADER_USER_ID, "u-1");
        servletReq.addHeader(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com");
        MockHttpServletResponse servletRes = new MockHttpServletResponse();
        Map<String, Object> attrs = new HashMap<>();

        boolean allowed = interceptor.beforeHandshake(
                new ServletServerHttpRequest(servletReq),
                new ServletServerHttpResponse(servletRes),
                wsHandler,
                attrs
        );

        assertTrue(allowed);
        Object userAttr = attrs.get(WebSocketHandshakeAuthInterceptor.WS_USER_ATTRIBUTE);
        assertInstanceOf(UserPrincipal.class, userAttr);
        UserPrincipal principal = (UserPrincipal) userAttr;
        assertEquals("u-1", principal.getUserId());
        assertEquals("alice@chat.com", principal.getEmail());
        assertEquals("ROLE_USER", principal.getRole());
    }

    @Test
    @DisplayName("Missing or invalid gateway secret rejects handshake with 403 Forbidden")
    void invalidSecretRejectedWith403() {
        MockHttpServletRequest servletReq = new MockHttpServletRequest();
        servletReq.addHeader(InternalGatewayFilter.HEADER_INTERNAL_SECRET, "wrong");
        MockHttpServletResponse servletRes = new MockHttpServletResponse();

        boolean allowed = interceptor.beforeHandshake(
                new ServletServerHttpRequest(servletReq),
                new ServletServerHttpResponse(servletRes),
                wsHandler,
                new HashMap<>()
        );

        assertFalse(allowed);
        assertEquals(HttpStatus.FORBIDDEN.value(), servletRes.getStatus());
    }

    @Test
    @DisplayName("Missing X-User-Email or X-User-Id rejects handshake with 401 Unauthorized")
    void missingUserHeadersRejectedWith401() {
        MockHttpServletRequest servletReq = new MockHttpServletRequest();
        servletReq.addHeader(InternalGatewayFilter.HEADER_INTERNAL_SECRET, SECRET);
        servletReq.addHeader(InternalGatewayFilter.HEADER_USER_ID, "u-1");
        MockHttpServletResponse servletRes = new MockHttpServletResponse();

        boolean allowed = interceptor.beforeHandshake(
                new ServletServerHttpRequest(servletReq),
                new ServletServerHttpResponse(servletRes),
                wsHandler,
                new HashMap<>()
        );

        assertFalse(allowed);
        assertEquals(HttpStatus.UNAUTHORIZED.value(), servletRes.getStatus());
    }

    @Test
    @DisplayName("Blank secret fails @PostConstruct configuration check")
    void blankSecretFailsValidation() {
        WebSocketHandshakeAuthInterceptor unconfigured = new WebSocketHandshakeAuthInterceptor();
        ReflectionTestUtils.setField(unconfigured, "expectedInternalSecret", "  ");
        assertThrows(IllegalStateException.class,
                () -> ReflectionTestUtils.invokeMethod(unconfigured, "validateConfiguration"));
    }
}
