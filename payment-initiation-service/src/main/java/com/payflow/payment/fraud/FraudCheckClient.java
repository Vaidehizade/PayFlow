package com.payflow.payment.fraud;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Same shape as refund-service's PaymentServiceClient / rag-assistant's PaymentLookupClient. */
@Component
public class FraudCheckClient {

    private final RestClient restClient;

    public FraudCheckClient(RestClient.Builder restClientBuilder,
                             @Value("${payflow.fraud-service.base-url}") String baseUrl) {
        this.restClient = restClientBuilder.baseUrl(baseUrl).build();
    }

    public FraudCheckResult check(String customerId, long amountMinor, String currency) {
        FraudScoreResponse response = restClient.post()
                .uri("/fraud/score")
                .body(new FraudScoreRequest(customerId, amountMinor, currency))
                .retrieve()
                .body(FraudScoreResponse.class);
        if (response == null) {
            throw new IllegalStateException("Fraud service returned an empty response");
        }
        return "BLOCK".equals(response.decision())
                ? FraudCheckResult.block(response.reason())
                : FraudCheckResult.allow(response.reason());
    }

    private record FraudScoreRequest(String customerId, long amountMinor, String currency) {
    }

    private record FraudScoreResponse(String id, String decision, String reason) {
    }
}
