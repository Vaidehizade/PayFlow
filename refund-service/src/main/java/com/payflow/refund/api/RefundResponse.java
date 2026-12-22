package com.payflow.refund.api;

import com.payflow.refund.domain.Refund;

import java.time.Instant;
import java.util.UUID;

public record RefundResponse(
        UUID id,
        String paymentId,
        String customerId,
        long amountMinor,
        String currency,
        String status,
        String gatewayRefundId,
        String failureCode,
        String failureMessage,
        Instant createdAt
) {
    public static RefundResponse from(Refund refund) {
        return new RefundResponse(
                refund.getId(), refund.getPaymentId(), refund.getCustomerId(), refund.getAmountMinor(),
                refund.getCurrency(), refund.getStatus().name(), refund.getGatewayRefundId(),
                refund.getFailureCode(), refund.getFailureMessage(), refund.getCreatedAt());
    }
}
