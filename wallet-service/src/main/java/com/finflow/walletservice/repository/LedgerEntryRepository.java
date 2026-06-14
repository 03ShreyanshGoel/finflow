package com.finflow.walletservice.repository;

import com.finflow.walletservice.entity.LedgerEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    /**
     * Wallet balance is NEVER stored as a column - it is always derived from the ledger.
     */
    @Query("""
            SELECT COALESCE(SUM(CASE WHEN e.entryType = 'CREDIT' THEN e.amount ELSE -e.amount END), 0)
            FROM LedgerEntry e WHERE e.walletId = :walletId
            """)
    BigDecimal computeBalance(@Param("walletId") UUID walletId);

    @Query("""
            SELECT e FROM LedgerEntry e
            WHERE e.walletId = :walletId
              AND e.createdAt >= COALESCE(:from, e.createdAt)
              AND e.createdAt <= COALESCE(:to, e.createdAt)
            ORDER BY e.createdAt DESC
            """)
    Page<LedgerEntry> findByWalletIdAndDateRange(@Param("walletId") UUID walletId,
                                                  @Param("from") Instant from,
                                                  @Param("to") Instant to,
                                                  Pageable pageable);

    long countByTransactionId(UUID transactionId);
}
