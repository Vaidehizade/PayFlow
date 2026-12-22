package com.payflow.notification.consumer;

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
