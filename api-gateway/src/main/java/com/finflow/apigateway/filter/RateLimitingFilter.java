package com.finflow.apigateway.filter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Simple in-memory fixed-window rate limiter. Runs after
 * {@link JwtAuthenticationFilter}, so authenticated requests are keyed by the
 * validated X-User-Id and unauthenticated requests (e.g. /auth/login) fall
 * back to the client IP. Each key is allowed {@code capacity} requests per
 * {@code windowSeconds}.
 */
@Component
public class RateLimitingFilter implements GlobalFilter, Ordered {

    private final int capacity;
    private final long windowMillis;
    private final Map<String, RequestWindow> windows = new ConcurrentHashMap<>();

    public RateLimitingFilter(
            @Value("${gateway.rate-limit.capacity:100}") int capacity,
            @Value("${gateway.rate-limit.window-seconds:60}") long windowSeconds) {
        this.capacity = capacity;
        this.windowMillis = windowSeconds * 1000;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String key = resolveClientKey(exchange);
        RequestWindow window = windows.computeIfAbsent(key, k -> new RequestWindow());
        if (!window.tryConsume(windowMillis, capacity)) {
            return GatewayResponseWriter.writeError(exchange, HttpStatus.TOO_MANY_REQUESTS,
                    "RATE_LIMIT_EXCEEDED", "Too many requests. Please try again later.");
        }
        return chain.filter(exchange);
    }

    private String resolveClientKey(ServerWebExchange exchange) {
        String userId = exchange.getRequest().getHeaders().getFirst("X-User-Id");
        if (userId != null && !userId.isBlank()) {
            return userId;
        }
        InetSocketAddress remoteAddress = exchange.getRequest().getRemoteAddress();
        return remoteAddress != null && remoteAddress.getAddress() != null
                ? remoteAddress.getAddress().getHostAddress()
                : "unknown";
    }

    @Override
    public int getOrder() {
        return -150;
    }

    private static final class RequestWindow {
        private long windowStart = System.currentTimeMillis();
        private int count = 0;

        synchronized boolean tryConsume(long windowMillis, int capacity) {
            long now = System.currentTimeMillis();
            if (now - windowStart >= windowMillis) {
                windowStart = now;
                count = 0;
            }
            count++;
            return count <= capacity;
        }
    }
}
