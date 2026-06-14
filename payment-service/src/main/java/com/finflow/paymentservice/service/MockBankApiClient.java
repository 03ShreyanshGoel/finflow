package com.finflow.paymentservice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Simulates calling an external bank's API. Real bank integrations are out of
 * scope, so this client deterministically declines any request for exactly
 * {@link #FAILURE_TRIGGER_AMOUNT}, which lets tests and demos exercise the
 * compensating-transaction path without relying on randomness.
 */
@Component
public class MockBankApiClient {

    private static final Logger log = LoggerFactory.getLogger(MockBankApiClient.class);

    public static final BigDecimal FAILURE_TRIGGER_AMOUNT = new BigDecimal("99999.99");

    public BankResponse processTopUp(UUID userId, BigDecimal amount, String referenceId) {
        if (amount.compareTo(FAILURE_TRIGGER_AMOUNT) == 0) {
            log.warn("Mock bank declined top-up userId={} referenceId={}", userId, referenceId);
            return BankResponse.failure("Bank declined the top-up request");
        }
        String bankReferenceId = "BANK-TOPUP-" + UUID.randomUUID();
        log.info("Mock bank approved top-up userId={} amount={} bankReferenceId={}", userId, amount, bankReferenceId);
        return BankResponse.success(bankReferenceId);
    }

    public BankResponse processWithdrawal(UUID userId, BigDecimal amount, String referenceId) {
        if (amount.compareTo(FAILURE_TRIGGER_AMOUNT) == 0) {
            log.warn("Mock bank declined withdrawal userId={} referenceId={}", userId, referenceId);
            return BankResponse.failure("Bank rejected the withdrawal request");
        }
        String bankReferenceId = "BANK-WTHD-" + UUID.randomUUID();
        log.info("Mock bank approved withdrawal userId={} amount={} bankReferenceId={}", userId, amount, bankReferenceId);
        return BankResponse.success(bankReferenceId);
    }
}
