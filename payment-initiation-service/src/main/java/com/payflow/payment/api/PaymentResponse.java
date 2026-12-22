package com.payflow.payment.api;

import com.payflow.payment.domain.Payment;

import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(
        UUID id,
        String customerId,
        long amountMinor,
        String currency,
        String status,
        String gatewayPaymentId,
        String failureCode,
        String failureMessage,
        boolean testMode,
        Instant createdAt
) {
    public static PaymentResponse from(Payment payment) {
        return new PaymentResponse(
                payment.getId(),
                payment.getCustomerId(),
                payment.getAmountMinor(),
                payment.getCurrency(),
                payment.getStatus().name(),
                payment.getGatewayPaymentId(),
                payment.getFailureCode(),
                payment.getFailureMessage(),
                payment.isTestMode(),
                payment.getCreatedAt()
        );
    }
}
