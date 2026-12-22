package com.payflow.ledger.consumer;

/** Local copy of the JSON shape refund-service publishes inside EventEnvelope.payload. */
public record RefundEventPayload(
        String refundId,
        String paymentId,
        String customerId,
        long amountMinor,
        String currency,
        String status,
        String gatewayRefundId,
        String failureCode,
        String failureMessage
) {
}
