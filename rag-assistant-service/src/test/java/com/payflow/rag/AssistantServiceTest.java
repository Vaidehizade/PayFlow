package com.payflow.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.rag.api.AskRequest;
import com.payflow.rag.api.AskResponse;
import com.payflow.rag.assistant.AssistantService;
import com.payflow.rag.assistant.UnmatchedFailureCodeRepository;
import com.payflow.rag.client.PaymentLookupClient;
import com.payflow.rag.client.PaymentSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AssistantServiceTest {

    private VectorStore vectorStore;
    private PaymentLookupClient paymentLookupClient;
    private ChatClient chatClient;
    private ChatClient.ChatClientRequestSpec requestSpec;
    private UnmatchedFailureCodeRepository unmatchedFailureCodeRepository;
    private AssistantService assistantService;

    @BeforeEach
    void setUp() {
        vectorStore = mock(VectorStore.class);
        paymentLookupClient = mock(PaymentLookupClient.class);
        when(paymentLookupClient.getPayment(any())).thenReturn(Optional.empty());

        chatClient = mock(ChatClient.class);
        requestSpec = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec callResponseSpec = mock(ChatClient.CallResponseSpec.class);
        ChatClient.StreamResponseSpec streamResponseSpec = mock(ChatClient.StreamResponseSpec.class);
        when(chatClient.prompt()).thenReturn(requestSpec);
        when(requestSpec.system(anyString())).thenReturn(requestSpec);
        when(requestSpec.user(anyString())).thenReturn(requestSpec);
        when(requestSpec.advisors(any(java.util.function.Consumer.class))).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callResponseSpec);
        when(requestSpec.stream()).thenReturn(streamResponseSpec);
        when(callResponseSpec.content()).thenReturn("Your card was declined per card_declined.md.");
        when(streamResponseSpec.content()).thenReturn(Flux.just("Your ", "card ", "was declined."));

        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        when(builder.defaultAdvisors(any(Advisor.class))).thenReturn(builder);
        when(builder.build()).thenReturn(chatClient);

        ChatMemory chatMemory = mock(ChatMemory.class);
        unmatchedFailureCodeRepository = mock(UnmatchedFailureCodeRepository.class);
        assistantService = new AssistantService(builder, vectorStore, paymentLookupClient, new ObjectMapper(), chatMemory,
                unmatchedFailureCodeRepository);
    }

    @Test
    void refusesToAnswerWhenNothingIsGroundedInsteadOfCallingTheLlm() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        AskResponse response = assistantService.ask(new AskRequest("why did this fail", null, null));

        assertThat(response.grounded()).isFalse();
        assertThat(response.answer()).contains("don't have enough information");
        verifyNoInteractions(chatClient);
    }

    @Test
    void answersWithCitedSourcesWhenRunbookMatches() {
        Document doc = Document.builder()
                .id("doc-1")
                .text("# Runbook: card_declined\n...")
                .metadata(Map.of("filename", "card_declined.md", "failureCode", "card_declined"))
                .build();
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(doc));

        AskResponse response = assistantService.ask(new AskRequest("why was my card declined?", null, null));

        assertThat(response.grounded()).isTrue();
        assertThat(response.sources()).containsExactly("card_declined.md");
        assertThat(response.answer()).contains("card_declined.md");
    }

    @Test
    void enrichesSearchQueryWithLiveFailureCodeWhenTransactionIdGiven() {
        when(paymentLookupClient.getPayment("pay-1")).thenReturn(
                Optional.of(new PaymentSnapshot("pay-1", "cust-1", 1000, "usd", "FAILED", "insufficient_funds", "no funds")));
        Document doc = Document.builder()
                .id("doc-2")
                .text("# Runbook: insufficient_funds\n...")
                .metadata(Map.of("filename", "insufficient_funds.md", "failureCode", "insufficient_funds"))
                .build();
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(doc));

        AskResponse response = assistantService.ask(new AskRequest("why did payment pay-1 fail?", "pay-1", null));

        assertThat(response.liveTransactionFailureCode()).isEqualTo("insufficient_funds");
        verify(vectorStore).similaritySearch(argThat((SearchRequest req) -> req.getQuery().contains("insufficient_funds")));
    }

    @Test
    void recordsAnUnmatchedFailureCodeWhenALiveCodeHasNoRunbookAtAll() {
        when(paymentLookupClient.getPayment("pay-2")).thenReturn(
                Optional.of(new PaymentSnapshot("pay-2", "cust-1", 1000, "usd", "FAILED", "some_brand_new_code", "unseen")));
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        AskResponse response = assistantService.ask(new AskRequest("why did payment pay-2 fail?", "pay-2", null));

        assertThat(response.grounded()).isFalse();
        verify(unmatchedFailureCodeRepository, times(1)).recordSighting("some_brand_new_code");
    }

    @Test
    void streamingRefusalEmitsMetaThenOneTokenEventWithoutCallingTheLlm() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        List<String> lines = assistantService.askStream(new AskRequest("why did this fail", null, null)).collectList().block();

        assertThat(lines).hasSize(2);
        assertThat(lines.get(0)).contains("\"type\":\"meta\"");
        assertThat(lines.get(1)).contains("\"type\":\"token\"").contains("don't have enough information");
        verify(requestSpec, never()).stream();
    }

    @Test
    void streamingGroundedAnswerEmitsMetaThenEachTokenChunk() {
        Document doc = Document.builder()
                .id("doc-1")
                .text("# Runbook: card_declined\n...")
                .metadata(Map.of("filename", "card_declined.md", "failureCode", "card_declined"))
                .build();
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(doc));

        Flux<String> stream = assistantService.askStream(new AskRequest("why was my card declined?", null, null));

        StepVerifier.create(stream)
                .expectNextMatches(line -> line.contains("\"type\":\"meta\"") && line.contains("card_declined.md"))
                .expectNextMatches(line -> line.contains("\"type\":\"token\"") && line.contains("Your "))
                .expectNextMatches(line -> line.contains("\"type\":\"token\"") && line.contains("card "))
                .expectNextMatches(line -> line.contains("\"type\":\"token\"") && line.contains("was declined."))
                .verifyComplete();
    }
}
