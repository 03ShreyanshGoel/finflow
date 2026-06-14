package com.finflow.walletservice.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransactionResponse(
        UUID id,
        UUID transactionId,
        String entryType,
        BigDecimal amount,
        String description,
        Instant createdAt
) {}
