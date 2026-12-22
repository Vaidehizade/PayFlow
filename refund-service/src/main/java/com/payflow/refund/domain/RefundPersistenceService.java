package com.payflow.refund.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.common.event.EventTypes;
import com.payflow.refund.outbox.OutboxEvent;
import com.payflow.refund.outbox.OutboxEventRepository;
import com.payflow.refund.outbox.RefundEventPayload;
import com.payflow.refund.repository.RefundRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Transactional-outbox write for refunds — Refund row + OutboxEvent committed together, same rationale as payment-initiation-service's PaymentPersistenceService. */
@Service
public class RefundPersistenceService {

    private final RefundRepository refundRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    public RefundPersistenceService(RefundRepository refundRepository, OutboxEventRepository outboxEventRepository,
                                     ObjectMapper objectMapper) {
        this.refundRepository = refundRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void saveWithOutboxEvent(Refund refund, String correlationId) {
        refundRepository.save(refund);

        String eventType = refund.getStatus() == RefundStatus.SUCCEEDED
                ? EventTypes.REFUND_SUCCEEDED
                : EventTypes.REFUND_FAILED;

        outboxEventRepository.save(new OutboxEvent(
                refund.getId().toString(), eventType, writeJson(refund), correlationId));
    }

    /** Used only by the saga-compensation path: refund already SUCCEEDED, now flips to FAILED_COMPENSATED. */
    @Transactional
    public void saveCompensation(Refund refund, String correlationId) {
        refundRepository.save(refund);
        outboxEventRepository.save(new OutboxEvent(
                refund.getId().toString(), EventTypes.REFUND_COMPENSATED, writeJson(refund), correlationId));
    }

    private String writeJson(Refund refund) {
        try {
            RefundEventPayload payload = new RefundEventPayload(
                    refund.getId().toString(), refund.getPaymentId(), refund.getCustomerId(),
                    refund.getAmountMinor(), refund.getCurrency(), refund.getStatus().name(),
                    refund.getGatewayRefundId(), refund.getFailureCode(), refund.getFailureMessage());
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize refund event payload", e);
        }
    }
}
