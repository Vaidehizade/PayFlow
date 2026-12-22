package com.payflow.ledger.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.common.event.EventEnvelope;
import com.payflow.common.event.EventTypes;
import com.payflow.common.event.PayflowTopics;
import com.payflow.ledger.domain.LedgerPostingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class LedgerEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(LedgerEventConsumer.class);

    private final LedgerPostingService postingService;
    private final ObjectMapper objectMapper;

    public LedgerEventConsumer(LedgerPostingService postingService, ObjectMapper objectMapper) {
        this.postingService = postingService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = PayflowTopics.PAYMENT_EVENTS, groupId = "ledger-service")
    public void onPaymentEvent(String message) throws Exception {
        EventEnvelope envelope = objectMapper.readValue(message, EventEnvelope.class);
        if (EventTypes.PAYMENT_SUCCEEDED.equals(envelope.eventType())) {
            PaymentEventPayload payload = objectMapper.readValue(envelope.payload(), PaymentEventPayload.class);
            postingService.postPaymentSucceeded(envelope.eventId(), payload.paymentId(), payload.customerId(),
                    payload.amountMinor(), payload.currency());
        } else {
            // PaymentFailed and anything else we don't yet have a posting rule for: no money moved.
            postingService.acknowledgeNoOp(envelope.eventId());
        }
        log.info("Consumed {} (eventId={}) from {}", envelope.eventType(), envelope.eventId(), PayflowTopics.PAYMENT_EVENTS);
    }

    @KafkaListener(topics = PayflowTopics.REFUND_EVENTS, groupId = "ledger-service")
    public void onRefundEvent(String message) throws Exception {
        EventEnvelope envelope = objectMapper.readValue(message, EventEnvelope.class);
        if (EventTypes.REFUND_SUCCEEDED.equals(envelope.eventType())) {
            RefundEventPayload payload = objectMapper.readValue(envelope.payload(), RefundEventPayload.class);
            postingService.postRefundSucceeded(envelope.eventId(), payload.refundId(), payload.paymentId(),
                    payload.customerId(), payload.amountMinor(), payload.currency());
        } else {
            // RefundFailed / RefundCompensated: the saga already decided no money should move.
            postingService.acknowledgeNoOp(envelope.eventId());
        }
        log.info("Consumed {} (eventId={}) from {}", envelope.eventType(), envelope.eventId(), PayflowTopics.REFUND_EVENTS);
    }
}
