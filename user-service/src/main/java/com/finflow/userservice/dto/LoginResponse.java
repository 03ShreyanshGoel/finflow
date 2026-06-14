package com.finflow.userservice.dto;

import java.time.Instant;
import java.util.UUID;

public record LoginResponse(
        String token,
        Instant expiresAt,
        UUID userId,
        String role
) {}
