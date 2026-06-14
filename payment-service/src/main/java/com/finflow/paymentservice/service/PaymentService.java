package com.finflow.paymentservice.service;

import com.finflow.common.constants.KafkaTopics;
import com.finflow.common.events.PaymentFailedEvent;
import com.finflow.common.exception.KycNotVerifiedException;
import com.finflow.common.exception.PaymentFailedBusinessException;
import com.finflow.paymentservice.client.UserServiceClient;
import com.finflow.paymentservice.client.WalletServiceClient;
import com.finflow.paymentservice.client.dto.CreditDebitResponse;
import com.finflow.paymentservice.client.dto.InternalUserResponse;
import com.finflow.paymentservice.dto.PaymentResponse;
import com.finflow.paymentservice.dto.TopUpRequest;
import com.finflow.paymentservice.dto.TransactionResponse;
import com.finflow.paymentservice.dto.WithdrawalRequest;
import com.finflow.paymentservice.entity.PaymentStatus;
import com.finflow.paymentservice.entity.PaymentTransaction;
import com.finflow.paymentservice.entity.PaymentType;
import com.finflow.paymentservice.repository.PaymentTransactionRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final String KYC_VERIFIED = "VERIFIED";
    private static final String COMPENSATION_SUFFIX = "-reversal";

    private final PaymentTransactionRepository paymentTransactionRepository;
    private final UserServiceClient userServiceClient;
    private final WalletServiceClient walletServiceClient;
    private final MockBankApiClient mockBankApiClient;
    private final IdempotencyStore idempotencyStore;
    private final OutboxEventWriter outboxEventWriter;

    /**
     * noRollbackFor: a bank decline still needs the FAILED transaction row and the
     * outbox PaymentFailedEvent to be committed even though the method throws.
     */
    @Transactional(noRollbackFor = PaymentFailedBusinessException.class)
    public PaymentResponse topUp(UUID userId, TopUpRequest request, String idempotencyKey) {
        idempotencyStore.evictIfExpired(idempotencyKey);
        Optional<PaymentResponse> cached = idempotencyStore.findCached(idempotencyKey, PaymentResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        InternalUserResponse user = userServiceClient.getUser(userId);
        if (!KYC_VERIFIED.equals(user.kycStatus())) {
            throw new KycNotVerifiedException("KYC verification is required to add money");
        }

        BankResponse bankResponse = mockBankApiClient.processTopUp(userId, request.amount(), idempotencyKey);
        if (!bankResponse.success()) {
            recordFailedTransaction(userId, PaymentType.TOPUP, request.amount(), bankResponse.failureReason());
            emitPaymentFailedEvent(userId, user.name(), PaymentType.TOPUP, request.amount(), bankResponse.failureReason());
            throw new PaymentFailedBusinessException(bankResponse.failureReason());
        }

        CreditDebitResponse credit = walletServiceClient.credit(userId, request.amount(), idempotencyKey);

        PaymentTransaction transaction = PaymentTransaction.builder()
                .userId(userId)
                .type(PaymentType.TOPUP)
                .amount(request.amount())
                .status(PaymentStatus.COMPLETED)
                .bankReferenceId(bankResponse.bankReferenceId())
                .build();
        paymentTransactionRepository.save(transaction);

        PaymentResponse response = new PaymentResponse(transaction.getId(), transaction.getType().name(),
                transaction.getStatus().name(), transaction.getAmount(), credit.newBalance());
        idempotencyStore.save(idempotencyKey, response);

        log.info("Top-up completed userId={} amount={} bankReferenceId={}", userId, request.amount(), bankResponse.bankReferenceId());
        return response;
    }

    @Transactional(noRollbackFor = PaymentFailedBusinessException.class)
    public PaymentResponse withdraw(UUID userId, WithdrawalRequest request, String idempotencyKey) {
        idempotencyStore.evictIfExpired(idempotencyKey);
        Optional<PaymentResponse> cached = idempotencyStore.findCached(idempotencyKey, PaymentResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        InternalUserResponse user = userServiceClient.getUser(userId);
        if (!KYC_VERIFIED.equals(user.kycStatus())) {
            throw new KycNotVerifiedException("KYC verification is required to withdraw money");
        }

        CreditDebitResponse debit = walletServiceClient.debit(userId, request.amount(), idempotencyKey);

        BankResponse bankResponse = mockBankApiClient.processWithdrawal(userId, request.amount(), idempotencyKey);
        if (!bankResponse.success()) {
            // Compensating transaction: the wallet was already debited above, so refund it now that the bank declined.
            walletServiceClient.credit(userId, request.amount(), idempotencyKey + COMPENSATION_SUFFIX);
            recordFailedTransaction(userId, PaymentType.WITHDRAWAL, request.amount(), bankResponse.failureReason());
            emitPaymentFailedEvent(userId, user.name(), PaymentType.WITHDRAWAL, request.amount(), bankResponse.failureReason());
            throw new PaymentFailedBusinessException(bankResponse.failureReason());
        }

        PaymentTransaction transaction = PaymentTransaction.builder()
                .userId(userId)
                .type(PaymentType.WITHDRAWAL)
                .amount(request.amount())
                .status(PaymentStatus.COMPLETED)
                .bankReferenceId(bankResponse.bankReferenceId())
                .build();
        paymentTransactionRepository.save(transaction);

        PaymentResponse response = new PaymentResponse(transaction.getId(), transaction.getType().name(),
                transaction.getStatus().name(), transaction.getAmount(), debit.newBalance());
        idempotencyStore.save(idempotencyKey, response);

        log.info("Withdrawal completed userId={} amount={} bankReferenceId={}", userId, request.amount(), bankResponse.bankReferenceId());
        return response;
    }

    @Transactional(readOnly = true)
    public Page<TransactionResponse> getTransactions(UUID userId, int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        return paymentTransactionRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable)
                .map(this::toTransactionResponse);
    }

    private void recordFailedTransaction(UUID userId, PaymentType type, BigDecimal amount, String failureReason) {
        PaymentTransaction transaction = PaymentTransaction.builder()
                .userId(userId)
                .type(type)
                .amount(amount)
                .status(PaymentStatus.FAILED)
                .failureReason(failureReason)
                .build();
        paymentTransactionRepository.save(transaction);
    }

    private void emitPaymentFailedEvent(UUID userId, String userName, PaymentType type, BigDecimal amount, String reason) {
        PaymentFailedEvent event = new PaymentFailedEvent(
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                userId.toString(),
                userName,
                amount,
                type.name(),
                reason,
                Instant.now()
        );
        outboxEventWriter.write(KafkaTopics.PAYMENT_FAILED, event);
    }

    private TransactionResponse toTransactionResponse(PaymentTransaction transaction) {
        return new TransactionResponse(
                transaction.getId(),
                transaction.getType().name(),
                transaction.getAmount(),
                transaction.getStatus().name(),
                transaction.getBankReferenceId(),
                transaction.getFailureReason(),
                transaction.getCreatedAt()
        );
    }
}
