package com.finflow.paymentservice.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record PaymentResponse(
        UUID transactionId,
        String type,
        String status,
        BigDecimal amount,
        BigDecimal walletBalance
) {}
