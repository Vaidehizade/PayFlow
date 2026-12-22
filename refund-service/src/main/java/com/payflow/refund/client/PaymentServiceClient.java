package com.payflow.refund.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * A synchronous REST call, deliberately, in an otherwise event-driven system: validating a brand
 * new refund request needs an up-to-the-moment answer to "does this payment exist, and how much
 * of it is refundable" before we decide to accept the request at all — that's a read-then-decide
 * step, not a fact to propagate after the decision is made (which is what the Kafka events are
 * for). Wrapped in its own circuit breaker so a slow/unhealthy payment-initiation-service fails
 * this request fast instead of hanging refund-service's threads.
 */
@Component
public class PaymentServiceClient {

    private final RestClient restClient;

    public PaymentServiceClient(RestClient.Builder builder,
                                 @Value("${payflow.payment-service.base-url}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    @CircuitBreaker(name = "paymentServiceLookup", fallbackMethod = "getPaymentFallback")
    public PaymentSnapshot getPayment(String paymentId) {
        try {
            return restClient.get()
                    .uri("/payments/{id}", paymentId)
                    .retrieve()
                    .body(PaymentSnapshot.class);
        } catch (RestClientException e) {
            throw new PaymentLookupException("Could not reach payment-initiation-service: " + e.getMessage());
        }
    }

    @SuppressWarnings("unused")
    private PaymentSnapshot getPaymentFallback(String paymentId, Throwable throwable) {
        throw new PaymentLookupException("payment-initiation-service is currently unavailable (circuit open): " + throwable.getMessage());
    }
}
