package com.finflow.apigateway.filter;

import com.finflow.apigateway.security.JwtValidator;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class JwtAuthenticationFilterTest {

    private static final String SECRET = "finflow-super-secret-jwt-signing-key-minimum-32-characters-long";

    private final JwtValidator jwtValidator = new JwtValidator(SECRET);
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtValidator);

    @Test
    void publicAuthPath_passesThroughWithoutToken() {
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/auth/login").build());

        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        filter.filter(exchange, ex -> {
            captured.set(ex);
            return Mono.empty();
        }).block();

        assertNotNull(captured.get());
    }

    @Test
    void protectedPath_withoutAuthorizationHeader_returns401() {
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/wallets/me/balance").build());

        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        filter.filter(exchange, ex -> {
            captured.set(ex);
            return Mono.empty();
        }).block();

        assertNull(captured.get());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void protectedPath_withValidToken_setsUserHeadersAndForwards() {
        String userId = "11111111-1111-1111-1111-111111111111";
        String token = issueToken(userId, "USER", Instant.now().plusSeconds(3600));

        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/wallets/me/balance")
                        .header("Authorization", "Bearer " + token)
                        .build());

        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        filter.filter(exchange, ex -> {
            captured.set(ex);
            return Mono.empty();
        }).block();

        assertNotNull(captured.get());
        assertEquals(userId, captured.get().getRequest().getHeaders().getFirst("X-User-Id"));
        assertEquals("USER", captured.get().getRequest().getHeaders().getFirst("X-User-Role"));
    }

    @Test
    void protectedPath_withExpiredToken_returns401() {
        String token = issueToken("11111111-1111-1111-1111-111111111111", "USER", Instant.now().minusSeconds(3600));

        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/wallets/me/balance")
                        .header("Authorization", "Bearer " + token)
                        .build());

        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        filter.filter(exchange, ex -> {
            captured.set(ex);
            return Mono.empty();
        }).block();

        assertNull(captured.get());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    private String issueToken(String userId, String role, Instant expiry) {
        return Jwts.builder()
                .subject(userId)
                .claim("role", role)
                .issuedAt(Date.from(Instant.now().minusSeconds(10)))
                .expiration(Date.from(expiry))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}
