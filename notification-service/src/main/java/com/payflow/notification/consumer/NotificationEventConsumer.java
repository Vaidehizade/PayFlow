package com.payflow.notification.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.common.event.EventEnvelope;
import com.payflow.common.event.EventTypes;
import com.payflow.common.event.PayflowTopics;
import com.payflow.notification.domain.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class NotificationEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(NotificationEventConsumer.class);

    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    public NotificationEventConsumer(NotificationService notificationService, ObjectMapper objectMapper) {
        this.notificationService = notificationService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = PayflowTopics.PAYMENT_EVENTS, groupId = "notification-service")
    public void onPaymentEvent(String message) throws Exception {
        EventEnvelope envelope = objectMapper.readValue(message, EventEnvelope.class);
        PaymentEventPayload payload = objectMapper.readValue(envelope.payload(), PaymentEventPayload.class);

        String text = switch (envelope.eventType()) {
            case EventTypes.PAYMENT_SUCCEEDED -> "Your payment of %d %s succeeded.".formatted(payload.amountMinor(), payload.currency());
            case EventTypes.PAYMENT_FAILED -> "Your payment of %d %s failed: %s".formatted(payload.amountMinor(), payload.currency(), payload.failureMessage());
            default -> null;
        };
        if (text != null) {
            notificationService.send(envelope.eventId(), envelope.eventType(), payload.customerId(), "EMAIL", text);
        }
    }

    @KafkaListener(topics = PayflowTopics.REFUND_EVENTS, groupId = "notification-service")
    public void onRefundEvent(String message) throws Exception {
        EventEnvelope envelope = objectMapper.readValue(message, EventEnvelope.class);

        if (EventTypes.REFUND_LEDGER_REJECTED.equals(envelope.eventType())) {
            return; // internal signal, not yet a customer-facing or final outcome — see RefundCompensated below
        }

        RefundEventPayload payload = objectMapper.readValue(envelope.payload(), RefundEventPayload.class);
        String channel = "EMAIL";
        String recipient = payload.customerId();
        String text = switch (envelope.eventType()) {
            case EventTypes.REFUND_SUCCEEDED -> "Your refund of %d %s was processed.".formatted(payload.amountMinor(), payload.currency());
            case EventTypes.REFUND_FAILED -> "Your refund request failed: %s".formatted(payload.failureMessage());
            default -> null;
        };

        if (EventTypes.REFUND_COMPENSATED.equals(envelope.eventType())) {
            channel = "OPS_ALERT";
            recipient = "ops-team";
            text = "Refund %s for payment %s needs manual reconciliation: %s"
                    .formatted(payload.refundId(), payload.paymentId(), payload.failureMessage());
        }

        if (text != null) {
            notificationService.send(envelope.eventId(), envelope.eventType(), recipient, channel, text);
        }
        log.info("Processed {} (eventId={})", envelope.eventType(), envelope.eventId());
    }
}
