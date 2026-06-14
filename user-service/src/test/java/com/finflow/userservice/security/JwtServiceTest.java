package com.finflow.userservice.security;

import com.finflow.userservice.constants.KycStatus;
import com.finflow.userservice.constants.UserRole;
import com.finflow.userservice.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "test-secret-key-for-jwt-signing-minimum-32-characters-long";

    private JwtService jwtService;
    private User user;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService(SECRET);
        user = User.builder()
                .id(UUID.randomUUID())
                .name("Test User")
                .email("test@example.com")
                .phone("9999999999")
                .password("hashed")
                .kycStatus(KycStatus.VERIFIED)
                .role(UserRole.USER)
                .build();
    }

    @Test
    void issueToken_thenValidate_returnsExpectedClaims() {
        String token = jwtService.issueToken(user);

        Claims claims = jwtService.validateToken(token);

        assertThat(claims.getSubject()).isEqualTo(user.getId().toString());
        assertThat(claims.get("email", String.class)).isEqualTo(user.getEmail());
        assertThat(claims.get("role", String.class)).isEqualTo(user.getRole());
        assertThat(claims.get("kycStatus", String.class)).isEqualTo(user.getKycStatus());
        assertThat(claims.getExpiration()).isAfter(new Date());
    }

    @Test
    void validateToken_withExpiredToken_throwsExpiredJwtException() {
        Instant now = Instant.now();
        String expiredToken = Jwts.builder()
                .subject(user.getId().toString())
                .claim("email", user.getEmail())
                .claim("role", user.getRole())
                .claim("kycStatus", user.getKycStatus())
                .issuedAt(Date.from(now.minusSeconds(7200)))
                .expiration(Date.from(now.minusSeconds(3600)))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();

        assertThatThrownBy(() -> jwtService.validateToken(expiredToken))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void validateToken_withTamperedToken_throwsSignatureException() {
        String token = jwtService.issueToken(user);
        // Flip the last character of the signature to corrupt it.
        char last = token.charAt(token.length() - 1);
        char replacement = last == 'A' ? 'B' : 'A';
        String tampered = token.substring(0, token.length() - 1) + replacement;

        assertThatThrownBy(() -> jwtService.validateToken(tampered))
                .isInstanceOf(SignatureException.class);
    }
}
