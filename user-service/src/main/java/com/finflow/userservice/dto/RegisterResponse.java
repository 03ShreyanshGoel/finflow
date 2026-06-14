package com.finflow.userservice.dto;

import java.util.UUID;

public record RegisterResponse(
        UUID userId,
        String email,
        String message
) {}
