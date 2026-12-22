package com.payflow.refund.outbox;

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
