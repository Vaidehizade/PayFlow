package com.payflow.refund.saga;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.common.event.EventEnvelope;
import com.payflow.common.event.EventTypes;
import com.payflow.common.event.PayflowTopics;
import com.payflow.refund.domain.Refund;
import com.payflow.refund.domain.RefundPersistenceService;
import com.payflow.refund.repository.RefundRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * The compensating step of the refund saga: ledger-service already told us (via
 * RefundLedgerRejected) that the gateway refund it was told about can't be reconciled against the
 * ledger. We can't un-refund the customer's card, so "compensate" here means: flip this refund's
 * record to FAILED_COMPENSATED (so nobody downstream treats it as a clean success) and emit
 * RefundCompensated so notification-service can alert a human. The ledger itself stays correct —
 * it simply never posted the bad entries — so the only thing actually inconsistent is this one
 * refund row, and it's now loudly marked as such instead of silently wrong.
 */
@Component
public class RefundCompensationConsumer {

    private static final Logger log = LoggerFactory.getLogger(RefundCompensationConsumer.class);

    private final RefundRepository refundRepository;
    private final RefundPersistenceService persistenceService;
    private final ProcessedEventRepository processedEventRepository;
    private final ObjectMapper objectMapper;

    public RefundCompensationConsumer(RefundRepository refundRepository, RefundPersistenceService persistenceService,
                                       ProcessedEventRepository processedEventRepository, ObjectMapper objectMapper) {
        this.refundRepository = refundRepository;
        this.persistenceService = persistenceService;
        this.processedEventRepository = processedEventRepository;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = PayflowTopics.REFUND_EVENTS, groupId = "refund-service-compensation")
    @Transactional
    public void onRefundEvent(String message) throws Exception {
        EventEnvelope envelope = objectMapper.readValue(message, EventEnvelope.class);
        if (!EventTypes.REFUND_LEDGER_REJECTED.equals(envelope.eventType())) {
            return; // RefundSucceeded/RefundFailed were emitted BY this service — not ours to react to.
        }
        if (processedEventRepository.existsById(envelope.eventId())) {
            return;
        }

        RefundLedgerRejectedPayload payload = objectMapper.readValue(envelope.payload(), RefundLedgerRejectedPayload.class);
        Refund refund = refundRepository.findById(UUID.fromString(payload.refundId())).orElse(null);
        if (refund == null) {
            log.error("RefundLedgerRejected for unknown refund {} — cannot compensate", payload.refundId());
        } else {
            refund.markCompensated(payload.reason());
            persistenceService.saveCompensation(refund, envelope.correlationId());
            log.error("Refund {} compensated (FAILED_COMPENSATED): {}", refund.getId(), payload.reason());
        }
        processedEventRepository.save(new ProcessedEvent(envelope.eventId()));
    }
}
