package com.payflow.payment.fraud;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Wraps {@link FraudCheckClient} with a circuit breaker and an explicit fail-OPEN decision: if
 * the fraud service is unreachable or its breaker is open, payments are still ALLOWED through
 * rather than blocked. The reasoning: fraud-service going down is OUR infrastructure problem, not
 * evidence this particular charge is risky — refusing every payment in the platform because one
 * internal scoring service is unavailable would be a worse outcome than temporarily accepting the
 * (small, time-boxed) risk of an unscored charge. The fallback still logs loudly so this is never
 * silent. See ResilientStripeGateway for why this needs its own bean (self-invocation / AOP proxy).
 */
@Component
public class ResilientFraudGateway {

    private static final Logger log = LoggerFactory.getLogger(ResilientFraudGateway.class);

    private final FraudCheckClient delegate;

    public ResilientFraudGateway(FraudCheckClient delegate) {
        this.delegate = delegate;
    }

    @CircuitBreaker(name = "fraudCheck", fallbackMethod = "checkFallback")
    public FraudCheckResult check(String customerId, long amountMinor, String currency) {
        return delegate.check(customerId, amountMinor, currency);
    }

    @SuppressWarnings("unused") // invoked reflectively by resilience4j
    private FraudCheckResult checkFallback(String customerId, long amountMinor, String currency, Throwable throwable) {
        log.warn("Fraud service unavailable, failing OPEN (payment allowed without a fraud score) for customer={}: {}",
                customerId, throwable.toString());
        return FraudCheckResult.allow("fraud_service_unavailable_failed_open");
    }
}
