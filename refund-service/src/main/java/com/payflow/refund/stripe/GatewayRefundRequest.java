package com.payflow.refund.stripe;

public record GatewayRefundRequest(
        String idempotencyKey,
        String gatewayPaymentId,
        long amountMinor,
        String currency,
        String reason
) {
}
