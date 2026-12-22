package com.payflow.payment.stripe;

/**
 * A normal, expected business outcome (the card issuer said no) — NOT an infrastructure fault.
 * This is intentionally excluded from the Resilience4j circuit breaker's failure count (see
 * resilience4j.circuitbreaker.instances.stripeGateway.ignore-exceptions in application.yml):
 * a flood of declined test cards must never trip the breaker and block *other customers'* good
 * cards from being charged. Only {@link PaymentGatewayException} (timeouts, 5xx, network errors)
 * counts toward the breaker.
 */
public class CardDeclinedException extends RuntimeException {

    private final String failureCode;

    public CardDeclinedException(String failureCode, String message) {
        super(message);
        this.failureCode = failureCode;
    }

    public String getFailureCode() {
        return failureCode;
    }
}
