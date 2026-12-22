package com.payflow.fraud.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

public record FraudCheckRequest(
        @NotBlank String customerId,
        @Positive long amountMinor,
        @NotBlank String currency
) {
}
