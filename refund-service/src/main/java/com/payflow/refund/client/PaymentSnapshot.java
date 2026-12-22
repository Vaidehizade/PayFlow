package com.payflow.refund.client;

/** What refund-service needs from payment-initiation-service's PaymentResponse — its own read model, not a shared DTO (see EventEnvelope's javadoc for why). */
public record PaymentSnapshot(
        String id,
        String customerId,
        long amountMinor,
        String currency,
        String status,
        String gatewayPaymentId
) {
}
