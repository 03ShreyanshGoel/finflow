package com.finflow.walletservice.controller;

import com.finflow.common.exception.ValidationException;
import com.finflow.walletservice.dto.BalanceResponse;
import com.finflow.walletservice.dto.TransactionResponse;
import com.finflow.walletservice.dto.TransferRequest;
import com.finflow.walletservice.dto.TransferResponse;
import com.finflow.walletservice.service.TransferService;
import com.finflow.walletservice.service.WalletService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/wallets")
@RequiredArgsConstructor
public class WalletController {

    private static final int MAX_PAGE_SIZE = 100;

    private final WalletService walletService;
    private final TransferService transferService;

    @PostMapping("/transfer")
    public ResponseEntity<TransferResponse> transfer(
            @RequestHeader("X-User-Id") UUID userId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody TransferRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ValidationException("Idempotency-Key header is required");
        }
        return ResponseEntity.ok(transferService.transfer(userId, request, idempotencyKey));
    }

    @GetMapping("/me/balance")
    public ResponseEntity<BalanceResponse> getBalance(@RequestHeader("X-User-Id") UUID userId) {
        return ResponseEntity.ok(walletService.getBalance(userId));
    }

    @GetMapping("/me/transactions")
    public ResponseEntity<Page<TransactionResponse>> getTransactions(
            @RequestHeader("X-User-Id") UUID userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        return ResponseEntity.ok(walletService.getTransactions(userId, safePage, safeSize, from, to));
    }
}
