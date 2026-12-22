package com.payflow.refund.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

public record CreateRefundRequest(
        @NotBlank String paymentId,
        @Positive long amountMinor,
        String reason
) {
}
