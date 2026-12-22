package com.payflow.refund.stripe;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Same self-invocation-avoidance rationale as ResilientStripeGateway in payment-initiation-service. */
@Component
public class ResilientStripeRefundGateway {

    private static final Logger log = LoggerFactory.getLogger(ResilientStripeRefundGateway.class);

    private final StripeRefundGatewayClient delegate;

    public ResilientStripeRefundGateway(StripeRefundGatewayClient delegate) {
        this.delegate = delegate;
    }

    @CircuitBreaker(name = "stripeRefundGateway", fallbackMethod = "refundFallback")
    @Retry(name = "stripeRefundGateway", fallbackMethod = "refundFallback")
    public GatewayRefundResult refund(GatewayRefundRequest request) {
        return delegate.refund(request);
    }

    @SuppressWarnings("unused")
    private GatewayRefundResult refundFallback(GatewayRefundRequest request, Throwable throwable) {
        if (throwable instanceof RefundDeniedException denied) {
            throw denied;
        }
        log.warn("Stripe refund gateway call failed after retries / circuit open: {}", throwable.toString());
        throw new RefundGatewayException("Refund gateway is currently unavailable, please retry shortly", throwable);
    }
}
