package com.payflow.mcp.client;

public record PaymentSnapshot(
        String id,
        String customerId,
        long amountMinor,
        String currency,
        String status,
        String gatewayPaymentId,
        String failureCode,
        String failureMessage,
        boolean testMode,
        String createdAt
) {
}
