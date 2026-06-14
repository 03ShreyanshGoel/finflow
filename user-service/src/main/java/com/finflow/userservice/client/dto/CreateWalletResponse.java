package com.finflow.userservice.client.dto;

import java.util.UUID;

public record CreateWalletResponse(UUID walletId, UUID userId, String currency) {}
