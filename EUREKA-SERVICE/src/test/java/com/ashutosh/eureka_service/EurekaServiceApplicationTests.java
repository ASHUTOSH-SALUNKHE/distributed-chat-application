package com.ashutosh.eureka_service;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EurekaServiceApplicationTests {

    @LocalServerPort
    private int port;

    private RestClient restClient() {
        return RestClient.create("http://localhost:" + port);
    }

    @Test
    void contextLoads() {
    }

    @Test
    void eurekaAppsWithoutAuthReturns401() {
        HttpStatusCode status = restClient().get()
                .uri("/eureka/apps")
                .exchange((request, response) -> response.getStatusCode());

        assertThat(status).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void eurekaAppsWithValidBasicAuthReturns200() {
        String token = Base64.getEncoder()
                .encodeToString("eureka:dev-eureka-secret-2026".getBytes(StandardCharsets.UTF_8));

        HttpStatusCode status = restClient().get()
                .uri("/eureka/apps")
                .header(HttpHeaders.AUTHORIZATION, "Basic " + token)
                .exchange((request, response) -> response.getStatusCode());

        assertThat(status).isEqualTo(HttpStatus.OK);
    }

    @Test
    void actuatorHealthWithoutAuthReturns200() {
        HttpStatusCode status = restClient().get()
                .uri("/actuator/health")
                .exchange((request, response) -> response.getStatusCode());

        assertThat(status).isEqualTo(HttpStatus.OK);
    }
}
