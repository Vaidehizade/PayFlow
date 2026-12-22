package com.payflow.payment.outbox;

/** The JSON body carried inside {@code EventEnvelope.payload} for PaymentSucceeded / PaymentFailed. */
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
