package com.payflow.payment.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

public record CreatePaymentRequest(
        @NotBlank String customerId,
        @Positive long amountMinor,
        @NotBlank String currency,
        @NotBlank String paymentMethodToken
) {
}
