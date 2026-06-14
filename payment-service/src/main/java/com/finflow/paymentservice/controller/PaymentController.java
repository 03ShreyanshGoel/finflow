package com.finflow.paymentservice.controller;

import com.finflow.common.exception.ValidationException;
import com.finflow.paymentservice.dto.PaymentResponse;
import com.finflow.paymentservice.dto.TopUpRequest;
import com.finflow.paymentservice.dto.TransactionResponse;
import com.finflow.paymentservice.dto.WithdrawalRequest;
import com.finflow.paymentservice.service.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/payments")
@RequiredArgsConstructor
public class PaymentController {

    private static final int MAX_PAGE_SIZE = 100;

    private final PaymentService paymentService;

    @PostMapping("/topup")
    public ResponseEntity<PaymentResponse> topUp(
            @RequestHeader("X-User-Id") UUID userId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody TopUpRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ValidationException("Idempotency-Key header is required");
        }
        return ResponseEntity.ok(paymentService.topUp(userId, request, idempotencyKey));
    }

    @PostMapping("/withdraw")
    public ResponseEntity<PaymentResponse> withdraw(
            @RequestHeader("X-User-Id") UUID userId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody WithdrawalRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ValidationException("Idempotency-Key header is required");
        }
        return ResponseEntity.ok(paymentService.withdraw(userId, request, idempotencyKey));
    }

    @GetMapping("/me/transactions")
    public ResponseEntity<Page<TransactionResponse>> getTransactions(
            @RequestHeader("X-User-Id") UUID userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        return ResponseEntity.ok(paymentService.getTransactions(userId, safePage, safeSize));
    }
}
