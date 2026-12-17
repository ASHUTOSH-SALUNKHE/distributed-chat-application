package com.ashutosh.auth_service.authentication.service.captcha;

import com.ashutosh.auth_service.authentication.exception.CaptchaServiceUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class TurnstileCaptchaServiceTest {

    private static final String VERIFY_URL = "https://challenges.cloudflare.com/turnstile/v0/siteverify";

    @Test
    void testRejectsDummySecretInProdProfile() {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");

        TurnstileCaptchaService service = new TurnstileCaptchaService(
                "1x0000000000000000000000000000000AA",
                VERIFY_URL,
                prodEnv
        );

        assertThrows(IllegalStateException.class, service::validateConfiguration);
    }

    @Test
    void testVerifySuccess() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        TurnstileCaptchaService service = new TurnstileCaptchaService(
                "real-secret", VERIFY_URL, new MockEnvironment(), builder.build());
        service.validateConfiguration();

        server.expect(requestTo(VERIFY_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"success\":true}", MediaType.APPLICATION_JSON));
        assertTrue(service.verify("token-1", "127.0.0.1"));
        server.verify();
    }

    @Test
    void testVerifyFailureReturnsFalse() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        TurnstileCaptchaService service = new TurnstileCaptchaService(
                "real-secret", VERIFY_URL, new MockEnvironment(), builder.build());

        server.expect(requestTo(VERIFY_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(
                        "{\"success\":false,\"error-codes\":[\"invalid-input-response\"]}",
                        MediaType.APPLICATION_JSON));
        assertFalse(service.verify("bad-token", "127.0.0.1"));
        server.verify();
    }

    @Test
    void testVerifyUpstreamErrorThrowsServiceUnavailable() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        TurnstileCaptchaService service = new TurnstileCaptchaService(
                "real-secret", VERIFY_URL, new MockEnvironment(), builder.build());

        server.expect(requestTo(VERIFY_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());
        assertThrows(CaptchaServiceUnavailableException.class, () -> service.verify("token-2", "127.0.0.1"));
        server.verify();
    }
}
