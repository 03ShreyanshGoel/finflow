package com.finflow.apigateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class ApiGatewayApplicationTest {

    @Autowired
    private WebTestClient webTestClient;

    @Test
    void actuatorHealth_isReachableWithoutAuthentication() {
        webTestClient.get().uri("/actuator/health")
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void internalPath_isBlocked() {
        webTestClient.get().uri("/internal/users/11111111-1111-1111-1111-111111111111")
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void protectedRoute_withoutToken_isUnauthorized() {
        webTestClient.get().uri("/wallets/me/balance")
                .exchange()
                .expectStatus().isUnauthorized();
    }
}
