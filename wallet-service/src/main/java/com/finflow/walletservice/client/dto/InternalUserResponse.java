package com.finflow.walletservice.client.dto;

import java.util.UUID;

public record InternalUserResponse(
        UUID id,
        String name,
        String email,
        String kycStatus,
        String role
) {}
