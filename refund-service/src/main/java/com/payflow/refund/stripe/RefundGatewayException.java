package com.payflow.refund.stripe;

/** Transient/infrastructure failure talking to the gateway — counts toward the circuit breaker. */
public class RefundGatewayException extends RuntimeException {

    public RefundGatewayException(String message, Throwable cause) {
        super(message, cause);
    }

    public RefundGatewayException(String message) {
        super(message);
    }
}
