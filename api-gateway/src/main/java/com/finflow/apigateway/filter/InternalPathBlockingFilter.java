package com.finflow.apigateway.filter;

import org.springframework.core.Ordered;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Blocks any externally-routed request to a service's /internal/** endpoints.
 * These endpoints are reserved for direct service-to-service calls authenticated
 * via X-Internal-Key and must never be reachable through the public gateway.
 */
@Component
public class InternalPathBlockingFilter implements GlobalFilter, Ordered {

    private static final String INTERNAL_SEGMENT = "/internal/";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        if (path.contains(INTERNAL_SEGMENT)) {
            return GatewayResponseWriter.writeError(exchange, HttpStatus.NOT_FOUND, "NOT_FOUND", "Resource not found");
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return -250;
    }
}
