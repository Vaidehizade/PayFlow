package com.payflow.rag.assistant;

import com.payflow.common.error.PayflowException;
import org.springframework.http.HttpStatus;

/**
 * Retrieval/grounding succeeded, but the final Claude call failed — most commonly because
 * ANTHROPIC_API_KEY is missing or invalid. Surfaced as a clear, actionable message rather than a
 * bare 500: the caller (dashboard, curl, an MCP tool) should be told what to actually fix, not
 * just that something went wrong somewhere.
 */
public class AssistantGenerationException extends PayflowException {

    public AssistantGenerationException(String message, Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "ASSISTANT_GENERATION_UNAVAILABLE", message);
        initCause(cause);
    }
}
