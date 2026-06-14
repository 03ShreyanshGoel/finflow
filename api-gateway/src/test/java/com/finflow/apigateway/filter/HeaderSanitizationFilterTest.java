package com.finflow.apigateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertNull;

class HeaderSanitizationFilterTest {

    private final HeaderSanitizationFilter filter = new HeaderSanitizationFilter();

    @Test
    void spoofableHeaders_areStrippedBeforeForwarding() {
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/wallets/me/balance")
                        .header("X-User-Id", "spoofed-user")
                        .header("X-User-Role", "ADMIN")
                        .header("X-Internal-Key", "spoofed-key")
                        .build());

        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        filter.filter(exchange, ex -> {
            captured.set(ex);
            return Mono.empty();
        }).block();

        assertNull(captured.get().getRequest().getHeaders().getFirst("X-User-Id"));
        assertNull(captured.get().getRequest().getHeaders().getFirst("X-User-Role"));
        assertNull(captured.get().getRequest().getHeaders().getFirst("X-Internal-Key"));
    }
}
