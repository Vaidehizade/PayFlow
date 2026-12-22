package com.payflow.payment.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.common.event.EventTypes;
import com.payflow.payment.outbox.OutboxEvent;
import com.payflow.payment.outbox.OutboxEventRepository;
import com.payflow.payment.outbox.PaymentEventPayload;
import com.payflow.payment.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The transactional-outbox write: the Payment row and its OutboxEvent are saved in exactly one
 * database transaction, which is the whole point — Kafka never sees a payment that didn't
 * durably commit, and no commit can "lose" its event to a crash between the DB write and the
 * Kafka publish.
 */
@Service
public class PaymentPersistenceService {

    private final PaymentRepository paymentRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    public PaymentPersistenceService(PaymentRepository paymentRepository,
                                      OutboxEventRepository outboxEventRepository,
                                      ObjectMapper objectMapper) {
        this.paymentRepository = paymentRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void saveWithOutboxEvent(Payment payment, String correlationId) {
        paymentRepository.save(payment);

        String eventType = payment.getStatus() == PaymentStatus.SUCCEEDED
                ? EventTypes.PAYMENT_SUCCEEDED
                : EventTypes.PAYMENT_FAILED;

        PaymentEventPayload payload = new PaymentEventPayload(
                payment.getId().toString(),
                payment.getCustomerId(),
                payment.getAmountMinor(),
                payment.getCurrency(),
                payment.getStatus().name(),
                payment.getGatewayPaymentId(),
                payment.getFailureCode(),
                payment.getFailureMessage()
        );

        String payloadJson = writeJson(payload);
        outboxEventRepository.save(
                new OutboxEvent(payment.getId().toString(), eventType, payloadJson, correlationId));
    }

    private String writeJson(PaymentEventPayload payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize payment event payload", e);
        }
    }
}
