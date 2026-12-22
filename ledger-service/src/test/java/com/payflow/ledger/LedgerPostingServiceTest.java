package com.payflow.ledger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.payflow.ledger.consumer.ProcessedEventRepository;
import com.payflow.ledger.domain.EntryDirection;
import com.payflow.ledger.domain.LedgerAccounts;
import com.payflow.ledger.domain.LedgerEntry;
import com.payflow.ledger.domain.LedgerPostingService;
import com.payflow.ledger.repository.LedgerEntryRepository;
import com.payflow.ledger.repository.LedgerTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class LedgerPostingServiceTest {

    private LedgerTransactionRepository transactionRepository;
    private LedgerEntryRepository entryRepository;
    private ProcessedEventRepository processedEventRepository;
    private KafkaTemplate<String, String> kafkaTemplate;
    private LedgerPostingService postingService;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        transactionRepository = mock(LedgerTransactionRepository.class);
        entryRepository = mock(LedgerEntryRepository.class);
        processedEventRepository = mock(ProcessedEventRepository.class);
        kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        postingService = new LedgerPostingService(transactionRepository, entryRepository, processedEventRepository,
                kafkaTemplate, new ObjectMapper().registerModule(new JavaTimeModule()));
    }

    @Test
    void paymentSucceededPostsTwoBalancedEntries() {
        when(processedEventRepository.existsById("evt-1")).thenReturn(false);

        boolean applied = postingService.postPaymentSucceeded("evt-1", "pay-1", "cust-1", 1500, "usd");

        assertThat(applied).isTrue();
        ArgumentCaptor<LedgerEntry> captor = ArgumentCaptor.forClass(LedgerEntry.class);
        verify(entryRepository, times(2)).save(captor.capture());

        List<LedgerEntry> entries = captor.getAllValues();
        long debits = entries.stream().filter(e -> e.getDirection() == EntryDirection.DEBIT).mapToLong(LedgerEntry::getAmountMinor).sum();
        long credits = entries.stream().filter(e -> e.getDirection() == EntryDirection.CREDIT).mapToLong(LedgerEntry::getAmountMinor).sum();
        assertThat(debits).isEqualTo(credits).isEqualTo(1500L);
        verify(processedEventRepository, times(1)).save(any());
    }

    @Test
    void redeliveredEventIsANoOp() {
        when(processedEventRepository.existsById("evt-1")).thenReturn(true);

        boolean applied = postingService.postPaymentSucceeded("evt-1", "pay-1", "cust-1", 1500, "usd");

        assertThat(applied).isFalse();
        verifyNoInteractions(transactionRepository);
        verifyNoInteractions(entryRepository);
    }

    @Test
    void refundSucceededReversesThePaymentEntriesWhenReceivableCoversIt() {
        when(processedEventRepository.existsById("evt-2")).thenReturn(false);
        when(entryRepository.balanceFor(LedgerAccounts.merchantReceivable("cust-1"))).thenReturn(2000L);

        postingService.postRefundSucceeded("evt-2", "ref-1", "pay-1", "cust-1", 1500, "usd");

        ArgumentCaptor<LedgerEntry> captor = ArgumentCaptor.forClass(LedgerEntry.class);
        verify(entryRepository, times(2)).save(captor.capture());
        List<LedgerEntry> entries = captor.getAllValues();

        assertThat(entries).anySatisfy(e -> {
            assertThat(e.getAccountId()).isEqualTo("CASH");
            assertThat(e.getDirection()).isEqualTo(EntryDirection.CREDIT);
        });
        assertThat(entries).anySatisfy(e -> {
            assertThat(e.getAccountId()).isEqualTo("MERCHANT_RECEIVABLE:cust-1");
            assertThat(e.getDirection()).isEqualTo(EntryDirection.DEBIT);
        });
    }

    @Test
    void refundExceedingReceivableBalanceIsRejectedInsteadOfPosted() {
        when(processedEventRepository.existsById("evt-3")).thenReturn(false);
        when(entryRepository.balanceFor(LedgerAccounts.merchantReceivable("cust-1"))).thenReturn(500L);

        boolean applied = postingService.postRefundSucceeded("evt-3", "ref-2", "pay-2", "cust-1", 1500, "usd");

        assertThat(applied).isTrue(); // the rejection path still "applies" (marks processed) — it just doesn't post entries
        verifyNoInteractions(transactionRepository);
        verify(entryRepository, never()).save(any());
        verify(kafkaTemplate, times(1)).send(anyString(), eq("ref-2"), contains("RefundLedgerRejected"));
    }
}
