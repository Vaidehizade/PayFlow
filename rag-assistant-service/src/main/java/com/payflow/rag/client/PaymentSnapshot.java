package com.payflow.rag.client;

/** What the assistant needs from payment-initiation-service's PaymentResponse — its own read model (see EventEnvelope's javadoc in common for why this isn't a shared DTO). */
public record PaymentSnapshot(
        String id,
        String customerId,
        long amountMinor,
        String currency,
        String status,
        String failureCode,
        String failureMessage
) {
}
