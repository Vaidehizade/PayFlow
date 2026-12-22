package com.payflow.ledger.repository;

import com.payflow.ledger.domain.LedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    List<LedgerEntry> findByLedgerTransactionIdIn(List<UUID> ledgerTransactionIds);

    @Query("""
            select coalesce(sum(case when e.direction = 'CREDIT' then e.amountMinor else -e.amountMinor end), 0)
            from LedgerEntry e where e.accountId = :accountId
            """)
    long balanceFor(@Param("accountId") String accountId);
}
