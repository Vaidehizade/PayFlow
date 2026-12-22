package com.payflow.mcp.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class RagClient {

    private final RestClient restClient;

    public RagClient(RestClient.Builder builder, @Value("${payflow.rag-service.base-url}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    public AskResponseDto ask(String question, String transactionId) {
        String body = transactionId == null
                ? """
                  {"question":"%s"}
                  """.formatted(escape(question))
                : """
                  {"question":"%s","transactionId":"%s"}
                  """.formatted(escape(question), transactionId);

        return restClient.post()
                .uri("/assistant/ask")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(AskResponseDto.class);
    }

    public RunbookDto getRunbook(String failureCode) {
        return restClient.get().uri("/assistant/runbooks/{code}", failureCode).retrieve().body(RunbookDto.class);
    }

    private String escape(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public record AskResponseDto(String answer, java.util.List<String> sources, String liveTransactionStatus,
                                  String liveTransactionFailureCode, double confidence, boolean grounded) {
    }

    public record RunbookDto(String filename, String content) {
    }
}
