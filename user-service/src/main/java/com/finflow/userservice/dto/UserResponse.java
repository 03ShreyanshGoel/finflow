package com.finflow.userservice.dto;

import java.time.Instant;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String name,
        String email,
        String phone,
        String kycStatus,
        String role,
        Instant createdAt,
        Instant updatedAt
) {}
