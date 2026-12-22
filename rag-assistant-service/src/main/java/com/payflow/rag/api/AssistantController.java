package com.payflow.rag.api;

import com.payflow.common.error.NotFoundException;
import com.payflow.rag.assistant.AssistantService;
import jakarta.validation.Valid;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.util.List;

@RestController
@RequestMapping("/assistant")
public class AssistantController {

    private final AssistantService assistantService;
    private final VectorStore vectorStore;

    public AssistantController(AssistantService assistantService, VectorStore vectorStore) {
        this.assistantService = assistantService;
        this.vectorStore = vectorStore;
    }

    @PostMapping("/ask")
    public AskResponse ask(@Valid @RequestBody AskRequest request) {
        return assistantService.ask(request);
    }

    /**
     * Same grounding/guardrail logic as {@link #ask}, streamed. Kept as a separate endpoint
     * rather than a query-param flag on /ask — curl, MCP, and the test suite all want the simple
     * blocking shape, only the dashboard wants tokens.
     */
    @PostMapping(value = "/ask/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> askStream(@Valid @RequestBody AskRequest request) {
        return assistantService.askStream(request);
    }

    /** Exact, deterministic, no-LLM-call lookup — used by mcp-server's get_failure_runbook tool. */
    @GetMapping("/runbooks/{failureCode}")
    public RunbookResponse getRunbook(@PathVariable String failureCode) {
        List<Document> results = vectorStore.similaritySearch(SearchRequest.builder()
                .query(failureCode)
                .topK(1)
                .similarityThresholdAll()
                .filterExpression("failureCode == '" + failureCode + "'")
                .build());

        if (results.isEmpty()) {
            throw new NotFoundException("No runbook found for failure code " + failureCode);
        }
        Document doc = results.get(0);
        return new RunbookResponse(String.valueOf(doc.getMetadata().get("filename")), doc.getText());
    }

    public record RunbookResponse(String filename, String content) {
    }
}
