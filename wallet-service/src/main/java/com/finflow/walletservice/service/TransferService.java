package com.finflow.walletservice.service;

import com.finflow.common.constants.KafkaTopics;
import com.finflow.common.events.TransferCompletedEvent;
import com.finflow.common.exception.InsufficientBalanceException;
import com.finflow.common.exception.KycNotVerifiedException;
import com.finflow.common.exception.ValidationException;
import com.finflow.common.exception.WalletNotFoundException;
import com.finflow.walletservice.client.UserServiceClient;
import com.finflow.walletservice.client.dto.InternalUserResponse;
import com.finflow.walletservice.dto.TransferRequest;
import com.finflow.walletservice.dto.TransferResponse;
import com.finflow.walletservice.entity.EntryType;
import com.finflow.walletservice.entity.LedgerEntry;
import com.finflow.walletservice.entity.Wallet;
import com.finflow.walletservice.repository.LedgerEntryRepository;
import com.finflow.walletservice.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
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
public class TransferService {

    private static final Logger log = LoggerFactory.getLogger(TransferService.class);
    private static final String KYC_VERIFIED = "VERIFIED";

    private final WalletRepository walletRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final UserServiceClient userServiceClient;
    private final IdempotencyStore idempotencyStore;
    private final OutboxEventWriter outboxEventWriter;

    @Retryable(retryFor = ConcurrencyFailureException.class, maxAttempts = 10,
            backoff = @Backoff(delay = 25, multiplier = 2, maxDelay = 500))
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public TransferResponse transfer(UUID senderId, TransferRequest request, String idempotencyKey) {
        // Step 1: idempotency check is the FIRST operation - before any lock, balance check, or write.
        idempotencyStore.evictIfExpired(idempotencyKey);
        Optional<TransferResponse> cached = idempotencyStore.findCached(idempotencyKey, TransferResponse.class);
        if (cached.isPresent()) {
            log.info("Idempotent replay for key={} - returning cached transfer response", idempotencyKey);
            return cached.get();
        }

        UUID receiverId = request.receiverUserId();

        // Step 2: amount > 0 is enforced by bean validation (@DecimalMin) on TransferRequest.

        // Step 3: cannot transfer to self.
        if (senderId.equals(receiverId)) {
            throw new ValidationException("Cannot transfer money to yourself");
        }

        // Steps 4-5: both wallets must exist.
        Wallet senderWallet = walletRepository.findByUserId(senderId)
                .orElseThrow(() -> new WalletNotFoundException("Sender wallet not found"));
        Wallet receiverWallet = walletRepository.findByUserId(receiverId)
                .orElseThrow(() -> new WalletNotFoundException("Receiver wallet not found"));

        // Step 6: sender must be KYC VERIFIED. Also fetch both users' names for the outbox event.
        InternalUserResponse sender = userServiceClient.getUser(senderId);
        if (!KYC_VERIFIED.equals(sender.kycStatus())) {
            throw new KycNotVerifiedException("Sender KYC is not verified");
        }
        InternalUserResponse receiver = userServiceClient.getUser(receiverId);

        // Step 7: lock both wallets in a consistent (lexicographic userId) order to avoid deadlocks
        // on concurrent reverse transfers.
        UUID first = senderId.toString().compareTo(receiverId.toString()) < 0 ? senderId : receiverId;
        UUID second = senderId.toString().compareTo(receiverId.toString()) < 0 ? receiverId : senderId;
        walletRepository.lockWalletByUserId(first);
        walletRepository.lockWalletByUserId(second);

        // Step 8: balance check (after acquiring the lock).
        BigDecimal senderBalance = ledgerEntryRepository.computeBalance(senderWallet.getId());
        if (senderBalance.compareTo(request.amount()) < 0) {
            throw new InsufficientBalanceException("Wallet balance is insufficient");
        }

        // Step 9: generate the transaction id shared by both ledger entries.
        UUID transactionId = UUID.randomUUID();

        // Steps 10-11: debit sender, credit receiver.
        ledgerEntryRepository.save(LedgerEntry.builder()
                .walletId(senderWallet.getId())
                .transactionId(transactionId)
                .entryType(EntryType.DEBIT)
                .amount(request.amount())
                .description(request.description())
                .build());

        ledgerEntryRepository.save(LedgerEntry.builder()
                .walletId(receiverWallet.getId())
                .transactionId(transactionId)
                .entryType(EntryType.CREDIT)
                .amount(request.amount())
                .description(request.description())
                .build());

        // Step 12: recompute sender balance after the debit.
        BigDecimal newSenderBalance = ledgerEntryRepository.computeBalance(senderWallet.getId());

        // Step 13: build the response.
        TransferResponse response = new TransferResponse(transactionId, newSenderBalance, "SUCCESS");

        // Step 14: outbox event (published asynchronously by OutboxPublisher).
        TransferCompletedEvent event = new TransferCompletedEvent(
                UUID.randomUUID().toString(),
                transactionId.toString(),
                senderId.toString(),
                sender.name(),
                receiverId.toString(),
                receiver.name(),
                request.amount(),
                Instant.now()
        );
        outboxEventWriter.write(KafkaTopics.TRANSFER_COMPLETED, event);

        // Step 15: persist the idempotency record so retries return this exact response.
        idempotencyStore.save(idempotencyKey, response);

        log.info("Transfer completed transactionId={} sender={} receiver={} amount={}",
                transactionId, senderId, receiverId, request.amount());

        return response;
    }
}
