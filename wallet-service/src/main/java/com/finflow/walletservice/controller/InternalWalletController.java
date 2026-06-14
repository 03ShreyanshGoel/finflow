package com.finflow.walletservice.controller;

import com.finflow.common.exception.UnauthorizedException;
import com.finflow.walletservice.dto.CreateWalletRequest;
import com.finflow.walletservice.dto.CreateWalletResponse;
import com.finflow.walletservice.dto.CreditDebitRequest;
import com.finflow.walletservice.dto.CreditDebitResponse;
import com.finflow.walletservice.service.WalletService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/wallets")
@RequiredArgsConstructor
public class InternalWalletController {

    private static final String INTERNAL_KEY_HEADER = "X-Internal-Key";

    private final WalletService walletService;

    @Value("${internal.api-key}")
    private String internalApiKey;

    @PostMapping
    public ResponseEntity<CreateWalletResponse> createWallet(
            @RequestHeader(value = INTERNAL_KEY_HEADER, required = false) String internalKey,
            @Valid @RequestBody CreateWalletRequest request) {
        validateInternalKey(internalKey);
        return ResponseEntity.status(HttpStatus.CREATED).body(walletService.createWallet(request.userId()));
    }

    @PostMapping("/credit")
    public ResponseEntity<CreditDebitResponse> credit(
            @RequestHeader(value = INTERNAL_KEY_HEADER, required = false) String internalKey,
            @Valid @RequestBody CreditDebitRequest request) {
        validateInternalKey(internalKey);
        return ResponseEntity.ok(walletService.credit(request));
    }

    @PostMapping("/debit")
    public ResponseEntity<CreditDebitResponse> debit(
            @RequestHeader(value = INTERNAL_KEY_HEADER, required = false) String internalKey,
            @Valid @RequestBody CreditDebitRequest request) {
        validateInternalKey(internalKey);
        return ResponseEntity.ok(walletService.debit(request));
    }

    private void validateInternalKey(String providedKey) {
        if (providedKey == null || !internalApiKey.equals(providedKey)) {
            throw new UnauthorizedException("Invalid or missing internal API key");
        }
    }
}
