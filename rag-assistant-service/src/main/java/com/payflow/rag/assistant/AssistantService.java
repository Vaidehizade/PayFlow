package com.payflow.rag.assistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.rag.api.AskRequest;
import com.payflow.rag.api.AskResponse;
import com.payflow.rag.client.PaymentLookupClient;
import com.payflow.rag.client.PaymentSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The headline differentiator of this project: not generic "search the docs" RAG, but
 * TOOL-AUGMENTED grounding. Before touching the vector store, we try to resolve a real
 * transaction id (given explicitly, or found in the question text) against
 * payment-initiation-service and pull its ACTUAL failure code. That live fact both steers the
 * retrieval (the search query is enriched with the real code, not just the user's wording) and
 * is included directly in the prompt, so "why did payment X fail" gets an answer grounded in
 * what actually happened to X — not just whatever runbook sounds closest to the question.
 *
 * Hallucination guard: if nothing clears the similarity threshold (and no exact failureCode
 * match exists either), we never call the LLM at all — we say we don't know. A model will always
 * produce *a* plausible-sounding answer if you ask it; the discipline has to be enforced before
 * the prompt is built, not hoped for in the prompt wording.
 *
 * Retrieval (this class's {@link #ground} method) is shared between the blocking {@link #ask}
 * (used by curl, MCP, tests) and the streaming {@link #askStream} (used by the dashboard) — the
 * grounding decision must be identical either way; only what happens with a successful grounding
 * — one blocking LLM call vs. a token stream — differs. It's also where a live failure code that
 * matched no runbook at all gets recorded via UnmatchedFailureCodeRepository — the system's own
 * knowledge gaps, made queryable instead of buried in a log line.
 */
@Service
public class AssistantService {

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);

    private static final int TOP_K = 3;
    private static final double SIMILARITY_THRESHOLD = 0.45;
    private static final Pattern UUID_PATTERN = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private static final String SYSTEM_PROMPT = """
            You are PayFlow's payment support assistant. Answer ONLY using the context provided
            in the user message (runbook excerpts, and — when given — the live status of a real
            transaction). Weave the source runbook's filename naturally into your answer (e.g.
            "According to the card_declined runbook, ..."), not as a separate opening or closing
            statement. If the provided context does not actually answer the question, say plainly
            that you don't have enough information instead of guessing.
            """;

    private final ChatClient chatClient;
    private final VectorStore vectorStore;
    private final PaymentLookupClient paymentLookupClient;
    private final ObjectMapper objectMapper;
    private final UnmatchedFailureCodeRepository unmatchedFailureCodeRepository;

    public AssistantService(ChatClient.Builder chatClientBuilder, VectorStore vectorStore,
                             PaymentLookupClient paymentLookupClient, ObjectMapper objectMapper, ChatMemory chatMemory,
                             UnmatchedFailureCodeRepository unmatchedFailureCodeRepository) {
        // Registered as a DEFAULT advisor (applies to every prompt built from this ChatClient)
        // rather than attached per-call — the per-call piece is just which conversationId to use
        // (see resolveConversationId), set via .advisors(a -> a.param(...)) below.
        this.chatClient = chatClientBuilder.defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build()).build();
        this.vectorStore = vectorStore;
        this.paymentLookupClient = paymentLookupClient;
        this.objectMapper = objectMapper;
        this.unmatchedFailureCodeRepository = unmatchedFailureCodeRepository;
    }

    public AskResponse ask(AskRequest request) {
        Grounding grounding = ground(request);
        if (grounding.documents().isEmpty()) {
            return refusalResponse(grounding);
        }

        String conversationId = resolveConversationId(request);
        String answer;
        try {
            answer = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(buildUserPrompt(request.question(), grounding.payment(), grounding.documents()))
                    .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                    .call()
                    .content();
        } catch (RuntimeException e) {
            // Retrieval/grounding above already succeeded — this is specifically the LLM call
            // failing (model not loaded, provider misconfigured, network issue, timeout). Don't
            // let a message-less 500 reach the caller; say what actually broke.
            log.error("LLM generation failed after successful retrieval (transactionId={}): {}", grounding.transactionId(), e.toString());
            throw new AssistantGenerationException(
                    "The assistant found relevant information but could not generate an answer — "
                            + "the LLM call itself failed. Underlying error: " + e.getMessage(), e);
        }

        return new AskResponse(grounding.questionId(), answer, grounding.sources(), grounding.liveStatus(),
                grounding.liveFailureCode(), grounding.confidence(), true);
    }

    /**
     * SSE token stream for the dashboard. Each emitted line is a small single-line JSON object —
     * never a raw chunk of model output — specifically so a token containing a newline (quite
     * normal: bullet points, paragraph breaks) can never corrupt the SSE wire format, which only
     * tolerates multi-line "data:" fields if the producer re-prefixes every line itself. JSON
     * escaping sidesteps that entirely: "type":"meta" first (sources/confidence/live status/the
     * questionId feedback will reference — all known before the LLM is ever called), then one
     * "type":"token" per chunk.
     */
    public Flux<String> askStream(AskRequest request) {
        Grounding grounding = ground(request);

        if (grounding.documents().isEmpty()) {
            AskResponse refusal = refusalResponse(grounding);
            return Flux.just(toJson(StreamEvent.meta(refusal)), toJson(StreamEvent.token(refusal.answer())));
        }

        Flux<String> meta = Flux.just(toJson(StreamEvent.meta(new AskResponse(grounding.questionId(), null,
                grounding.sources(), grounding.liveStatus(), grounding.liveFailureCode(), grounding.confidence(), true))));

        String conversationId = resolveConversationId(request);
        Flux<String> tokens = chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(buildUserPrompt(request.question(), grounding.payment(), grounding.documents()))
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId))
                .stream()
                .content()
                .map(chunk -> toJson(StreamEvent.token(chunk)))
                .onErrorResume(e -> {
                    log.error("LLM streaming failed after successful retrieval (transactionId={}): {}", grounding.transactionId(), e.toString());
                    return Flux.just(toJson(StreamEvent.error(
                            "The assistant found relevant information but could not generate an answer — the LLM call itself failed: "
                                    + e.getMessage())));
                });

        return Flux.concat(meta, tokens);
    }

    private Grounding ground(AskRequest request) {
        UUID questionId = UUID.randomUUID();
        String transactionId = request.transactionId() != null ? request.transactionId() : extractTransactionId(request.question());
        Optional<PaymentSnapshot> payment = transactionId == null
                ? Optional.empty()
                : paymentLookupClient.getPayment(transactionId);

        String searchQuery = payment.map(p -> p.failureCode() + " " + request.question()).orElse(request.question());
        List<Document> documents = vectorStore.similaritySearch(SearchRequest.builder()
                .query(searchQuery)
                .topK(TOP_K)
                .similarityThreshold(SIMILARITY_THRESHOLD)
                .build());

        if (documents.isEmpty() && payment.isPresent() && payment.get().failureCode() != null) {
            // Safety net: semantic search found nothing confident enough, but we know the EXACT
            // failure code from the live lookup — fetch that runbook directly by metadata instead
            // of giving up.
            documents = vectorStore.similaritySearch(SearchRequest.builder()
                    .query(payment.get().failureCode())
                    .topK(1)
                    .similarityThresholdAll()
                    .filterExpression("failureCode == '" + payment.get().failureCode() + "'")
                    .build());

            if (documents.isEmpty()) {
                // Neither search strategy found anything for a failure code that genuinely
                // happened to a real payment — this is the system telling on itself.
                unmatchedFailureCodeRepository.recordSighting(payment.get().failureCode());
            }
        }

        if (documents.isEmpty()) {
            log.info("No grounding found for question (transactionId={}) — refusing to guess", transactionId);
        }

        List<String> sources = documents.stream()
                .map(d -> String.valueOf(d.getMetadata().get("filename")))
                .distinct()
                .toList();
        double confidence = documents.stream().mapToDouble(d -> d.getScore() == null ? 0.0 : d.getScore()).max().orElse(0.0);

        return new Grounding(questionId, transactionId, payment, documents, sources, confidence);
    }

    private AskResponse refusalResponse(Grounding grounding) {
        return new AskResponse(grounding.questionId(),
                "I don't have enough information to answer that confidently. I couldn't find a matching runbook, "
                        + "and" + (grounding.payment().isEmpty() ? " no transaction was found to look up." : " the transaction's failure code didn't match a known runbook."),
                List.of(), grounding.liveStatus(), grounding.liveFailureCode(), 0.0, false);
    }

    private String buildUserPrompt(String question, Optional<PaymentSnapshot> payment, List<Document> documents) {
        StringBuilder prompt = new StringBuilder();

        payment.ifPresent(p -> prompt.append("Live transaction data:\n")
                .append("- paymentId: ").append(p.id()).append('\n')
                .append("- status: ").append(p.status()).append('\n')
                .append("- failureCode: ").append(p.failureCode()).append('\n')
                .append("- failureMessage: ").append(p.failureMessage()).append("\n\n"));

        prompt.append("Runbook context:\n");
        for (Document document : documents) {
            prompt.append("--- Source: ").append(document.getMetadata().get("filename")).append(" ---\n")
                    .append(document.getText()).append("\n\n");
        }

        prompt.append("Question: ").append(question);
        return prompt.toString();
    }

    private String extractTransactionId(String question) {
        Matcher matcher = UUID_PATTERN.matcher(question);
        return matcher.find() ? matcher.group() : null;
    }

    /** See AskRequest's javadoc: no conversationId given means "don't share memory with anyone else," not "use the global default." */
    private String resolveConversationId(AskRequest request) {
        return request.conversationId() != null ? request.conversationId() : UUID.randomUUID().toString();
    }

    private String toJson(StreamEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize stream event", e);
        }
    }

    private record Grounding(UUID questionId, String transactionId, Optional<PaymentSnapshot> payment,
                              List<Document> documents, List<String> sources, double confidence) {
        String liveStatus() {
            return payment.map(PaymentSnapshot::status).orElse(null);
        }

        String liveFailureCode() {
            return payment.map(PaymentSnapshot::failureCode).orElse(null);
        }
    }

    /** The wire shape for each SSE line sent to the dashboard — see {@link #askStream}. */
    private record StreamEvent(String type, UUID questionId, String text, List<String> sources, String liveTransactionStatus,
                                String liveTransactionFailureCode, Double confidence, Boolean grounded) {
        static StreamEvent meta(AskResponse r) {
            return new StreamEvent("meta", r.questionId(), null, r.sources(), r.liveTransactionStatus(),
                    r.liveTransactionFailureCode(), r.confidence(), r.grounded());
        }

        static StreamEvent token(String text) {
            return new StreamEvent("token", null, text, null, null, null, null, null);
        }

        static StreamEvent error(String message) {
            return new StreamEvent("error", null, message, null, null, null, null, null);
        }
    }
}
