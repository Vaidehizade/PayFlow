package com.payflow.rag.api;

import jakarta.validation.constraints.NotBlank;

/**
 * conversationId is optional and deliberately NOT defaulted to Spring AI's shared
 * ChatMemory.DEFAULT_CONVERSATION_ID — callers that don't care about multi-turn (curl, the test
 * suite, mcp-server's ask_payment_assistant tool) each get their own fresh, isolated,
 * single-use conversation thread (see AssistantService) instead of silently accumulating shared
 * context with every other caller that also omitted it. The dashboard is the one caller that
 * deliberately reuses the same id across a session to get real follow-up behavior.
 */
public record AskRequest(@NotBlank String question, String transactionId, String conversationId) {
}
