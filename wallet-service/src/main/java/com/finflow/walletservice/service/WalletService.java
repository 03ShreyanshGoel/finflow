package com.finflow.walletservice.service;

import com.finflow.common.constants.KafkaTopics;
import com.finflow.common.events.PaymentCompletedEvent;
import com.finflow.common.exception.InsufficientBalanceException;
import com.finflow.common.exception.WalletNotFoundException;
import com.finflow.walletservice.client.UserServiceClient;
import com.finflow.walletservice.client.dto.InternalUserResponse;
import com.finflow.walletservice.dto.*;
import com.finflow.walletservice.entity.EntryType;
import com.finflow.walletservice.entity.LedgerEntry;
import com.finflow.walletservice.entity.Wallet;
import com.finflow.walletservice.repository.LedgerEntryRepository;
import com.finflow.walletservice.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WalletService {

    private static final Logger log = LoggerFactory.getLogger(WalletService.class);
    private static final String DEFAULT_CURRENCY = "INR";
    private static final String REVERSAL_SUFFIX = "-reversal";

    private final WalletRepository walletRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final UserServiceClient userServiceClient;
    private final IdempotencyStore idempotencyStore;
    private final OutboxEventWriter outboxEventWriter;

    @Transactional
    public CreateWalletResponse createWallet(UUID userId) {
        return walletRepository.findByUserId(userId)
                .map(w -> new CreateWalletResponse(w.getId(), w.getUserId(), w.getCurrency()))
                .orElseGet(() -> {
                    Wallet wallet = Wallet.builder()
                            .userId(userId)
                            .currency(DEFAULT_CURRENCY)
                            .build();
                    wallet = walletRepository.save(wallet);
                    log.info("Created wallet walletId={} userId={}", wallet.getId(), userId);
                    return new CreateWalletResponse(wallet.getId(), wallet.getUserId(), wallet.getCurrency());
                });
    }

    @Transactional(readOnly = true)
    public BalanceResponse getBalance(UUID userId) {
        Wallet wallet = walletRepository.findByUserId(userId)
                .orElseThrow(() -> new WalletNotFoundException("Wallet not found for user: " + userId));
        BigDecimal balance = ledgerEntryRepository.computeBalance(wallet.getId());
        return new BalanceResponse(wallet.getId(), balance, wallet.getCurrency());
    }

    @Transactional(readOnly = true)
    public Page<TransactionResponse> getTransactions(UUID userId, int page, int size, Instant from, Instant to) {
        Wallet wallet = walletRepository.findByUserId(userId)
                .orElseThrow(() -> new WalletNotFoundException("Wallet not found for user: " + userId));

        Pageable pageable = PageRequest.of(page, size);
        return ledgerEntryRepository.findByWalletIdAndDateRange(wallet.getId(), from, to, pageable)
                .map(this::toTransactionResponse);
    }

    @Retryable(retryFor = ConcurrencyFailureException.class, maxAttempts = 10,
            backoff = @Backoff(delay = 25, multiplier = 2, maxDelay = 500))
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public CreditDebitResponse credit(CreditDebitRequest request) {
        idempotencyStore.evictIfExpired(request.referenceId());
        Optional<CreditDebitResponse> cached = idempotencyStore.findCached(request.referenceId(), CreditDebitResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        Wallet wallet = walletRepository.lockWalletByUserId(request.userId())
                .orElseThrow(() -> new WalletNotFoundException("Wallet not found for user: " + request.userId()));

        LedgerEntry entry = LedgerEntry.builder()
                .walletId(wallet.getId())
                .transactionId(UUID.randomUUID())
                .entryType(EntryType.CREDIT)
                .amount(request.amount())
                .description("Credit - reference " + request.referenceId())
                .build();
        ledgerEntryRepository.save(entry);

        BigDecimal newBalance = ledgerEntryRepository.computeBalance(wallet.getId());
        CreditDebitResponse response = new CreditDebitResponse(wallet.getId(), newBalance);

        InternalUserResponse user = userServiceClient.getUser(request.userId());
        String type = request.referenceId().endsWith(REVERSAL_SUFFIX) ? "REVERSAL" : "TOPUP";
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                UUID.randomUUID().toString(),
                request.referenceId(),
                request.userId().toString(),
                user.name(),
                request.amount(),
                type,
                Instant.now()
        );
        outboxEventWriter.write(KafkaTopics.PAYMENT_COMPLETED, event);
        idempotencyStore.save(request.referenceId(), response);

        log.info("Credited wallet walletId={} amount={} referenceId={}",
                wallet.getId(), request.amount(), request.referenceId());
        return response;
    }

    @Retryable(retryFor = ConcurrencyFailureException.class, maxAttempts = 10,
            backoff = @Backoff(delay = 25, multiplier = 2, maxDelay = 500))
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public CreditDebitResponse debit(CreditDebitRequest request) {
        idempotencyStore.evictIfExpired(request.referenceId());
        Optional<CreditDebitResponse> cached = idempotencyStore.findCached(request.referenceId(), CreditDebitResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        Wallet wallet = walletRepository.lockWalletByUserId(request.userId())
                .orElseThrow(() -> new WalletNotFoundException("Wallet not found for user: " + request.userId()));

        BigDecimal currentBalance = ledgerEntryRepository.computeBalance(wallet.getId());
        if (currentBalance.compareTo(request.amount()) < 0) {
            throw new InsufficientBalanceException("Wallet balance is insufficient");
        }

        LedgerEntry entry = LedgerEntry.builder()
                .walletId(wallet.getId())
                .transactionId(UUID.randomUUID())
                .entryType(EntryType.DEBIT)
                .amount(request.amount())
                .description("Debit - reference " + request.referenceId())
                .build();
        ledgerEntryRepository.save(entry);

        BigDecimal newBalance = ledgerEntryRepository.computeBalance(wallet.getId());
        CreditDebitResponse response = new CreditDebitResponse(wallet.getId(), newBalance);

        InternalUserResponse user = userServiceClient.getUser(request.userId());
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                UUID.randomUUID().toString(),
                request.referenceId(),
                request.userId().toString(),
                user.name(),
                request.amount(),
                "WITHDRAWAL",
                Instant.now()
        );
        outboxEventWriter.write(KafkaTopics.PAYMENT_COMPLETED, event);
        idempotencyStore.save(request.referenceId(), response);

        log.info("Debited wallet walletId={} amount={} referenceId={}",
                wallet.getId(), request.amount(), request.referenceId());
        return response;
    }

    private TransactionResponse toTransactionResponse(LedgerEntry entry) {
        return new TransactionResponse(
                entry.getId(),
                entry.getTransactionId(),
                entry.getEntryType(),
                entry.getAmount(),
                entry.getDescription(),
                entry.getCreatedAt()
        );
    }
}
