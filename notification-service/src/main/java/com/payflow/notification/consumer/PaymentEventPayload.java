package com.payflow.notification.consumer;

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
