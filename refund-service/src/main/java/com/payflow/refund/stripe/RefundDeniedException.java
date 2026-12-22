package com.payflow.refund.stripe;

/** Normal business outcome (gateway says this refund can't be issued) — ignored by the circuit breaker, same rationale as CardDeclinedException in payment-initiation-service. */
public class RefundDeniedException extends RuntimeException {

    private final String failureCode;

    public RefundDeniedException(String failureCode, String message) {
        super(message);
        this.failureCode = failureCode;
    }

    public String getFailureCode() {
        return failureCode;
    }
}
