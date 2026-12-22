package com.payflow.mcp.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class RefundClient {

    private final RestClient restClient;

    public RefundClient(RestClient.Builder builder, @Value("${payflow.refund-service.base-url}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    public RefundResponseDto createRefund(String idempotencyKey, String paymentId, long amountMinor, String reason) {
        String body = """
                {"paymentId":"%s","amountMinor":%d,"reason":"%s"}
                """.formatted(paymentId, amountMinor, reason);
        return restClient.post()
                .uri("/refunds")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(RefundResponseDto.class);
    }
}
