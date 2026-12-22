package com.payflow.payment.stripe;

public record GatewayChargeRequest(
        String idempotencyKey,
        long amountMinor,
        String currency,
        String paymentMethodToken
) {
}
