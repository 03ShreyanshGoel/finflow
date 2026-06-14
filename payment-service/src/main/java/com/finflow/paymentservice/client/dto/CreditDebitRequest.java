package com.finflow.paymentservice.client.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record CreditDebitRequest(
        UUID userId,
        BigDecimal amount,
        String referenceId
) {}
