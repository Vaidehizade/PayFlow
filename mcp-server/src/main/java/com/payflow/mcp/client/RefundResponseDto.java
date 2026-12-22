package com.payflow.mcp.client;

public record RefundResponseDto(
        String id,
        String paymentId,
        String customerId,
        long amountMinor,
        String currency,
        String status,
        String gatewayRefundId,
        String failureCode,
        String failureMessage,
        String createdAt
) {
}
