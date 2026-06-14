package com.finflow.apigateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class InternalPathBlockingFilterTest {

    private final InternalPathBlockingFilter filter = new InternalPathBlockingFilter();

    @Test
    void internalPath_isBlockedWith404() {
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/internal/users/11111111-1111-1111-1111-111111111111").build());

        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        filter.filter(exchange, ex -> {
            captured.set(ex);
            return Mono.empty();
        }).block();

        assertNull(captured.get());
        assertEquals(HttpStatus.NOT_FOUND, exchange.getResponse().getStatusCode());
    }

    @Test
    void publicPath_isForwarded() {
        ServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/users/11111111-1111-1111-1111-111111111111").build());

        AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        filter.filter(exchange, ex -> {
            captured.set(ex);
            return Mono.empty();
        }).block();

        assertNotNull(captured.get());
    }
}
