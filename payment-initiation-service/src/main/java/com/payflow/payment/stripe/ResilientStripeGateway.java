package com.payflow.payment.stripe;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Wraps whichever {@link StripeGatewayClient} is active with retry + circuit breaker.
 *
 * This has to live in its own Spring bean rather than as a method on PaymentService: Resilience4j's
 * annotations work through a Spring AOP proxy, and a proxy can't intercept a method calling
 * another method on {@code this} (self-invocation bypasses the proxy entirely). Putting the
 * annotated method on a separate, injected bean is the standard fix.
 *
 * Both annotations ignore {@link CardDeclinedException} (see application.yml) — a wave of
 * declined test cards is a normal business outcome, not a sign the gateway is unhealthy, and it
 * must never trip the breaker for other customers' good cards.
 */
@Component
public class ResilientStripeGateway {

    private static final Logger log = LoggerFactory.getLogger(ResilientStripeGateway.class);

    private final StripeGatewayClient delegate;

    public ResilientStripeGateway(StripeGatewayClient delegate) {
        this.delegate = delegate;
    }

    @CircuitBreaker(name = "stripeGateway", fallbackMethod = "chargeFallback")
    @Retry(name = "stripeGateway", fallbackMethod = "chargeFallback")
    public GatewayChargeResult charge(GatewayChargeRequest request) {
        return delegate.charge(request);
    }

    @SuppressWarnings("unused") // invoked reflectively by resilience4j
    private GatewayChargeResult chargeFallback(GatewayChargeRequest request, Throwable throwable) {
        if (throwable instanceof CardDeclinedException cardDeclined) {
            throw cardDeclined;
        }
        log.warn("Stripe gateway call failed after retries / circuit open: {}", throwable.toString());
        throw new PaymentGatewayException("Payment gateway is currently unavailable, please retry shortly", throwable);
    }
}
