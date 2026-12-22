package com.payflow.ledger.api;

import com.payflow.ledger.domain.LedgerEntry;
import com.payflow.ledger.domain.LedgerTransaction;
import com.payflow.ledger.repository.LedgerEntryRepository;
import com.payflow.ledger.repository.LedgerTransactionRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class LedgerController {

    private final LedgerEntryRepository entryRepository;
    private final LedgerTransactionRepository transactionRepository;

    public LedgerController(LedgerEntryRepository entryRepository, LedgerTransactionRepository transactionRepository) {
        this.entryRepository = entryRepository;
        this.transactionRepository = transactionRepository;
    }

    @GetMapping("/ledger/accounts/{accountId}/balance")
    public BalanceResponse getBalance(@PathVariable String accountId) {
        return new BalanceResponse(accountId, entryRepository.balanceFor(accountId));
    }

    @GetMapping("/ledger/transactions/{referenceId}")
    public List<LedgerEntryResponse> getTransactionsForReference(@PathVariable String referenceId) {
        List<LedgerTransaction> transactions = transactionRepository.findByReferenceId(referenceId);
        List<java.util.UUID> transactionIds = transactions.stream().map(LedgerTransaction::getId).toList();
        if (transactionIds.isEmpty()) {
            return List.of();
        }
        List<LedgerEntry> entries = entryRepository.findByLedgerTransactionIdIn(transactionIds);
        return entries.stream().map(LedgerEntryResponse::from).toList();
    }

    public record BalanceResponse(String accountId, long balanceMinor) {
    }

    public record LedgerEntryResponse(String accountId, String direction, long amountMinor, String currency) {
        static LedgerEntryResponse from(LedgerEntry entry) {
            return new LedgerEntryResponse(entry.getAccountId(), entry.getDirection().name(),
                    entry.getAmountMinor(), entry.getCurrency());
        }
    }
}
