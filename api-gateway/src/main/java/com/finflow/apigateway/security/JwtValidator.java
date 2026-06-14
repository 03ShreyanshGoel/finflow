package com.finflow.apigateway.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Validates JWTs issued by user-service using the shared signing secret.
 * Throws {@link io.jsonwebtoken.JwtException} (including
 * {@link io.jsonwebtoken.ExpiredJwtException}) for invalid or expired tokens.
 */
@Component
public class JwtValidator {

    private final String secret;

    public JwtValidator(@Value("${jwt.secret}") String secret) {
        this.secret = secret;
    }

    public Claims validate(String token) {
        return Jwts.parser()
                .verifyWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
