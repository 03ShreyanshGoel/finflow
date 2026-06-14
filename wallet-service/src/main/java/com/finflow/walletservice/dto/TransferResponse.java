package com.finflow.walletservice.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record TransferResponse(
        UUID transactionId,
        BigDecimal senderBalance,
        String status
) {}
