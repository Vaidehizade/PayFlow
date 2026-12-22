package com.payflow.ledger.consumer;

/**
 * Local copy of the JSON shape payment-initiation-service publishes inside EventEnvelope.payload.
 * Deliberately not a shared Java class (see EventEnvelope's javadoc) — ledger-service owns its
 * own read model of what it needs from this event, independent of the producer's internal types.
 */
public record PaymentEventPayload(
        String paymentId,
        String customerId,
        long amountMinor,
        String currency,
        String status,
        String gatewayPaymentId,
        String failureCode,
        String failureMessage
) {
}
