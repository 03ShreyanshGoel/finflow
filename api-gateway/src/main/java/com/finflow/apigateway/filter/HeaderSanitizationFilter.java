package com.finflow.apigateway.filter;

import org.springframework.core.Ordered;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Strips identity and internal-trust headers from every incoming external request
 * so a client can never spoof X-User-Id / X-User-Role (set later by
 * {@link JwtAuthenticationFilter} after validating the JWT) or X-Internal-Key
 * (only ever set by services calling each other directly, never via the gateway).
 */
@Component
public class HeaderSanitizationFilter implements GlobalFilter, Ordered {

    private static final String[] STRIPPED_HEADERS = {"X-User-Id", "X-User-Role", "X-Internal-Key"};

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest.Builder requestBuilder = exchange.getRequest().mutate();
        for (String header : STRIPPED_HEADERS) {
            requestBuilder.headers(httpHeaders -> httpHeaders.remove(header));
        }
        return chain.filter(exchange.mutate().request(requestBuilder.build()).build());
    }

    @Override
    public int getOrder() {
        return -300;
    }
}
