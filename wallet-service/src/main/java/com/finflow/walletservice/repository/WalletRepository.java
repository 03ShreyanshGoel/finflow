package com.finflow.walletservice.repository;

import com.finflow.walletservice.entity.Wallet;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface WalletRepository extends JpaRepository<Wallet, UUID> {

    Optional<Wallet> findByUserId(UUID userId);

    boolean existsByUserId(UUID userId);

    /**
     * Acquires a row-level SELECT ... FOR UPDATE lock on the wallet owned by userId.
     * Callers must always lock wallets in a consistent (lexicographic userId) order
     * to avoid deadlocks on concurrent reverse transfers.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM Wallet w WHERE w.userId = :userId")
    Optional<Wallet> lockWalletByUserId(@Param("userId") UUID userId);
}
