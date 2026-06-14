package com.finflow.walletservice.dto;

import java.util.UUID;

public record CreateWalletResponse(
        UUID walletId,
        UUID userId,
        String currency
) {}
