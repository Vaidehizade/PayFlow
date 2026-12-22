package com.payflow.ledger.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.common.event.EventEnvelope;
import com.payflow.common.event.EventTypes;
import com.payflow.common.event.PayflowTopics;
import com.payflow.ledger.consumer.ProcessedEvent;
import com.payflow.ledger.consumer.ProcessedEventRepository;
import com.payflow.ledger.event.RefundLedgerRejectedPayload;
import com.payflow.ledger.repository.LedgerEntryRepository;
import com.payflow.ledger.repository.LedgerTransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LedgerPostingService {

    private static final Logger log = LoggerFactory.getLogger(LedgerPostingService.class);

    private final LedgerTransactionRepository transactionRepository;
    private final LedgerEntryRepository entryRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    public LedgerPostingService(LedgerTransactionRepository transactionRepository,
                                 LedgerEntryRepository entryRepository,
                                 ProcessedEventRepository processedEventRepository,
                                 KafkaTemplate<String, String> kafkaTemplate,
                                 ObjectMapper objectMapper) {
        this.transactionRepository = transactionRepository;
        this.entryRepository = entryRepository;
        this.processedEventRepository = processedEventRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * @return true if this event id was new and was just applied; false if it was a redelivery
     *         we already processed (the caller should still ack Kafka either way).
     */
    @Transactional
    public boolean postPaymentSucceeded(String eventId, String paymentId, String customerId,
                                         long amountMinor, String currency) {
        if (alreadyProcessed(eventId)) {
            return false;
        }
        LedgerTransaction txn = new LedgerTransaction(paymentId, "PAYMENT");
        transactionRepository.save(txn);
        // Money moves IN: debit CASH (we now hold it), credit what we owe the merchant for it.
        entryRepository.save(new LedgerEntry(txn.getId(), LedgerAccounts.CASH, EntryDirection.DEBIT, amountMinor, currency));
        entryRepository.save(new LedgerEntry(txn.getId(), LedgerAccounts.merchantReceivable(customerId),
                EntryDirection.CREDIT, amountMinor, currency));
        markProcessed(eventId);
        log.info("Posted PAYMENT ledger transaction {} for payment {}", txn.getId(), paymentId);
        return true;
    }

    /**
     * The gateway refund has ALREADY happened by the time this event arrives (refund-service only
     * emits RefundSucceeded after Stripe confirms it) — so this method cannot simply "fail" the
     * refund. If posting would be invalid (the receivable can't cover it — e.g. a bug or race let
     * two refunds through), we don't silently post a bad entry and we don't pretend nothing
     * happened: we reject it onto refund.events as RefundLedgerRejected, which refund-service's
     * saga-compensation consumer turns into FAILED_COMPENSATED — a loud, reconciliation-flagged
     * state instead of either a corrupted ledger or a quietly wrong refund record. This publish
     * is NOT routed through an outbox (see OutboxPublisher in payment-initiation-service for that
     * pattern): it's a metadata/compensation signal, not a money-moving fact, so a lost publish
     * here (Kafka down at the exact wrong instant) is an acceptable, explicitly-chosen gap — it
     * would just leave that one refund's compensation flag to be caught by manual reconciliation
     * instead of automatically, which is the honest trade-off for not adding a second outbox table.
     */
    @Transactional
    public boolean postRefundSucceeded(String eventId, String refundId, String paymentId, String customerId,
                                        long amountMinor, String currency) {
        if (alreadyProcessed(eventId)) {
            return false;
        }

        long receivableBalance = entryRepository.balanceFor(LedgerAccounts.merchantReceivable(customerId));
        if (amountMinor > receivableBalance) {
            markProcessed(eventId);
            String reason = "Refund amount %d exceeds merchant receivable balance %d for %s"
                    .formatted(amountMinor, receivableBalance, customerId);
            log.error("Rejecting refund ledger posting for refund {} (payment {}): {}", refundId, paymentId, reason);
            publishRejection(refundId, paymentId, reason);
            return true;
        }

        LedgerTransaction txn = new LedgerTransaction(refundId, "REFUND");
        transactionRepository.save(txn);
        // Mirror image of the payment entry: money moves OUT.
        entryRepository.save(new LedgerEntry(txn.getId(), LedgerAccounts.merchantReceivable(customerId),
                EntryDirection.DEBIT, amountMinor, currency));
        entryRepository.save(new LedgerEntry(txn.getId(), LedgerAccounts.CASH, EntryDirection.CREDIT, amountMinor, currency));
        markProcessed(eventId);
        log.info("Posted REFUND ledger transaction {} for refund {} (payment {})", txn.getId(), refundId, paymentId);
        return true;
    }

    private void publishRejection(String refundId, String paymentId, String reason) {
        try {
            RefundLedgerRejectedPayload payload = new RefundLedgerRejectedPayload(refundId, paymentId, reason);
            EventEnvelope envelope = EventEnvelope.create(
                    EventTypes.REFUND_LEDGER_REJECTED, refundId, null, objectMapper.writeValueAsString(payload));
            kafkaTemplate.send(PayflowTopics.REFUND_EVENTS, refundId, objectMapper.writeValueAsString(envelope));
        } catch (Exception e) {
            log.error("Failed to publish RefundLedgerRejected for refund {} — will rely on manual reconciliation", refundId, e);
        }
    }

    /** PaymentFailed / RefundFailed / RefundCompensated carry no money movement — just dedupe-mark them so a redelivery is still a no-op. */
    @Transactional
    public boolean acknowledgeNoOp(String eventId) {
        if (alreadyProcessed(eventId)) {
            return false;
        }
        markProcessed(eventId);
        return true;
    }

    private boolean alreadyProcessed(String eventId) {
        return processedEventRepository.existsById(eventId);
    }

    private void markProcessed(String eventId) {
        processedEventRepository.save(new ProcessedEvent(eventId));
    }
}
