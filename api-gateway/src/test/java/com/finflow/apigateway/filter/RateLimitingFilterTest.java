package com.finflow.apigateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RateLimitingFilterTest {

    @Test
    void requestsWithinCapacity_areForwarded_thenExcessIsRejected() {
        RateLimitingFilter filter = new RateLimitingFilter(2, 60);
        AtomicInteger chainCalls = new AtomicInteger();

        for (int i = 0; i < 2; i++) {
            ServerWebExchange exchange = exchangeFrom("/users/me");
            filter.filter(exchange, ex -> {
                chainCalls.incrementAndGet();
                return Mono.empty();
            }).block();
            assertEquals(null, exchange.getResponse().getStatusCode());
        }
        assertEquals(2, chainCalls.get());

        ServerWebExchange thirdExchange = exchangeFrom("/users/me");
        filter.filter(thirdExchange, ex -> {
            chainCalls.incrementAndGet();
            return Mono.empty();
        }).block();

        assertEquals(2, chainCalls.get());
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, thirdExchange.getResponse().getStatusCode());
    }

    @Test
    void differentUsers_haveIndependentLimits() {
        RateLimitingFilter filter = new RateLimitingFilter(1, 60);

        ServerWebExchange userA = exchangeFromUser("user-a");
        filter.filter(userA, ex -> Mono.empty()).block();

        ServerWebExchange userB = exchangeFromUser("user-b");
        AtomicInteger chainCalls = new AtomicInteger();
        filter.filter(userB, ex -> {
            chainCalls.incrementAndGet();
            return Mono.empty();
        }).block();

        assertEquals(1, chainCalls.get());
    }

    private ServerWebExchange exchangeFrom(String path) {
        return MockServerWebExchange.from(
                MockServerHttpRequest.get(path)
                        .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                        .build());
    }

    private ServerWebExchange exchangeFromUser(String userId) {
        return MockServerWebExchange.from(
                MockServerHttpRequest.get("/users/me")
                        .header("X-User-Id", userId)
                        .build());
    }
}
