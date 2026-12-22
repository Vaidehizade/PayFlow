package com.payflow.payment.stripe;

/** Transient/infrastructure failure talking to the gateway (timeout, 5xx, network blip) — this DOES count toward the circuit breaker. */
public class PaymentGatewayException extends RuntimeException {

    public PaymentGatewayException(String message, Throwable cause) {
        super(message, cause);
    }

    public PaymentGatewayException(String message) {
        super(message);
    }
}
