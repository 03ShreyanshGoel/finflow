package com.finflow.paymentservice.service;

public record BankResponse(
        boolean success,
        String bankReferenceId,
        String failureReason
) {

    public static BankResponse success(String bankReferenceId) {
        return new BankResponse(true, bankReferenceId, null);
    }

    public static BankResponse failure(String reason) {
        return new BankResponse(false, null, reason);
    }
}
