package com.finflow.userservice.dto;

import jakarta.validation.constraints.NotBlank;

public record KycUpdateRequest(

        @NotBlank(message = "kycStatus is required")
        String kycStatus
) {}
