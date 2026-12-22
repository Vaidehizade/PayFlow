package com.payflow.mcp.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;

@Component
public class PaymentClient {

    private final RestClient restClient;

    public PaymentClient(RestClient.Builder builder, @Value("${payflow.payment-service.base-url}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    public PaymentSnapshot getPayment(String paymentId) {
        return restClient.get().uri("/payments/{id}", paymentId).retrieve().body(PaymentSnapshot.class);
    }

    public List<PaymentSnapshot> listFailedPayments(String sinceDuration, int limit) {
        return restClient.get()
                .uri(uriBuilder -> uriBuilder.path("/payments")
                        .queryParam("status", "FAILED")
                        .queryParam("sinceDuration", sinceDuration)
                        .queryParam("limit", limit)
                        .build())
                .retrieve()
                .body(new org.springframework.core.ParameterizedTypeReference<List<PaymentSnapshot>>() {
                });
    }
}
