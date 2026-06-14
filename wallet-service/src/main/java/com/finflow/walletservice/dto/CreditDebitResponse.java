package com.finflow.walletservice.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record CreditDebitResponse(
        UUID walletId,
        BigDecimal newBalance
) {}
