package com.payflow.rag.client;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Optional;

/**
 * Live lookup of a transaction's actual failure code — this is what separates "why did THIS
 * payment fail" from generic doc search. Returns Optional.empty() (never throws) on any failure:
 * a down payment-initiation-service should degrade the assistant to doc-only grounding, not break
 * the whole /assistant/ask call.
 */
@Component
public class PaymentLookupClient {

    private static final Logger log = LoggerFactory.getLogger(PaymentLookupClient.class);

    private final RestClient restClient;

    public PaymentLookupClient(RestClient.Builder builder,
                                @Value("${payflow.payment-service.base-url}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    @CircuitBreaker(name = "paymentServiceLookup", fallbackMethod = "getPaymentFallback")
    public Optional<PaymentSnapshot> getPayment(String paymentId) {
        try {
            return Optional.ofNullable(restClient.get()
                    .uri("/payments/{id}", paymentId)
                    .retrieve()
                    .body(PaymentSnapshot.class));
        } catch (RestClientException e) {
            log.warn("Could not look up payment {}: {}", paymentId, e.getMessage());
            return Optional.empty();
        }
    }

    @SuppressWarnings("unused")
    private Optional<PaymentSnapshot> getPaymentFallback(String paymentId, Throwable throwable) {
        log.warn("payment-initiation-service unavailable (circuit open) looking up {}: {}", paymentId, throwable.toString());
        return Optional.empty();
    }
}
