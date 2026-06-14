package com.finflow.paymentservice.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransactionResponse(
        UUID id,
        String type,
        BigDecimal amount,
        String status,
        String bankReferenceId,
        String failureReason,
        Instant createdAt
) {}
