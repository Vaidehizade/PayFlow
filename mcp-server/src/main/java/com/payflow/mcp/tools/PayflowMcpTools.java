package com.payflow.mcp.tools;

import com.payflow.mcp.audit.McpAuditRepository;
import com.payflow.mcp.client.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Every tool here is a thin, read-mostly facade over the platform's own REST APIs — the tools
 * don't reimplement idempotency, the saga, or ledger logic; they just give an AI agent a safe,
 * narrow window into it. The one piece of logic that genuinely lives HERE rather than being
 * delegated is the test-mode guard in {@link #refundSandboxPayment}: this MCP server must never
 * be the reason real money moves, so it independently re-checks that invariant rather than
 * trusting it was enforced somewhere upstream.
 *
 * Every call — success or refusal — is also written to {@link McpAuditRepository}: the complete,
 * queryable history of everything an AI agent has ever done through this server (see
 * GET /mcp/invocations), not just the ones that happened to get refused.
 */
@Component
public class PayflowMcpTools {

    private static final Logger log = LoggerFactory.getLogger(PayflowMcpTools.class);

    private final PaymentClient paymentClient;
    private final RefundClient refundClient;
    private final RagClient ragClient;
    private final McpAuditRepository auditRepository;

    public PayflowMcpTools(PaymentClient paymentClient, RefundClient refundClient, RagClient ragClient,
                            McpAuditRepository auditRepository) {
        this.paymentClient = paymentClient;
        this.refundClient = refundClient;
        this.ragClient = ragClient;
        this.auditRepository = auditRepository;
    }

    @Tool(description = "Get the current status, amount, and (if failed) failure code/message for a single payment by its id.")
    public String getTransactionStatus(
            @ToolParam(description = "The payment id (UUID) to look up") String transactionId) {
        String args = "transactionId=" + transactionId;
        try {
            PaymentSnapshot payment = paymentClient.getPayment(transactionId);
            String result = """
                    paymentId: %s
                    status: %s
                    amount: %d %s
                    testMode: %s
                    gatewayPaymentId: %s
                    failureCode: %s
                    failureMessage: %s
                    """.formatted(payment.id(), payment.status(), payment.amountMinor(), payment.currency(),
                    payment.testMode(), payment.gatewayPaymentId(), payment.failureCode(), payment.failureMessage());
            audit("get_transaction_status", args, true, "status=" + payment.status());
            return result;
        } catch (RestClientException e) {
            audit("get_transaction_status", args, false, e.getMessage());
            return "Could not find a payment with id " + transactionId + ": " + e.getMessage();
        }
    }

    @Tool(description = "List recently failed payments, newest first, so an agent can triage what to investigate.")
    public String listFailedPayments(
            @ToolParam(description = "ISO-8601 duration to look back, e.g. PT24H for the last 24 hours") String sinceDuration,
            @ToolParam(description = "Maximum number of results to return") Integer limit) {
        String args = "sinceDuration=" + sinceDuration + ", limit=" + limit;
        try {
            List<PaymentSnapshot> failed = paymentClient.listFailedPayments(
                    sinceDuration == null ? "PT24H" : sinceDuration, limit == null ? 20 : limit);
            audit("list_failed_payments", args, true, failed.size() + " results");
            if (failed.isEmpty()) {
                return "No failed payments found in that window.";
            }
            return failed.stream()
                    .map(p -> "- %s | %d %s | %s | %s".formatted(p.id(), p.amountMinor(), p.currency(),
                            p.failureCode(), p.failureMessage()))
                    .collect(Collectors.joining("\n"));
        } catch (RestClientException e) {
            audit("list_failed_payments", args, false, e.getMessage());
            return "Could not list failed payments: " + e.getMessage();
        }
    }

    @Tool(description = "Issue a refund for a payment, but ONLY if that payment is in Stripe TEST mode — this tool refuses to touch anything else, regardless of what the caller asks.")
    public String refundSandboxPayment(
            @ToolParam(description = "The payment id (UUID) to refund") String transactionId,
            @ToolParam(description = "Amount to refund, in minor units (cents)") long amountMinor,
            @ToolParam(description = "Human-readable reason for the refund") String reason) {
        String args = "transactionId=" + transactionId + ", amountMinor=" + amountMinor + ", reason=" + reason;
        try {
            PaymentSnapshot payment = paymentClient.getPayment(transactionId);
            if (!payment.testMode()) {
                log.error("Refused refund_sandbox_payment for {} — payment is NOT test mode", transactionId);
                audit("refund_sandbox_payment", args, false, "refused: not a test-mode payment");
                return "Refused: payment " + transactionId + " is not a sandbox/test-mode payment. "
                        + "This tool will never issue a refund against a non-test payment.";
            }
            if (!"SUCCEEDED".equals(payment.status())) {
                audit("refund_sandbox_payment", args, false, "refused: not refundable (status=" + payment.status() + ")");
                return "Refused: payment " + transactionId + " is not in a refundable (SUCCEEDED) state (currently " + payment.status() + ").";
            }

            // Deterministic idempotency key derived from the call's own arguments: if an agent
            // (accidentally or via its own retry logic) calls this tool twice with the same
            // transactionId/amount/reason, refund-service's idempotency layer absorbs the
            // duplicate instead of issuing a second refund.
            String idempotencyKey = UUID.nameUUIDFromBytes(
                    (transactionId + ":" + amountMinor + ":" + reason).getBytes(StandardCharsets.UTF_8)).toString();

            RefundResponseDto refund = refundClient.createRefund(idempotencyKey, transactionId, amountMinor, reason);
            audit("refund_sandbox_payment", args, true, "status=" + refund.status());
            return """
                    Refund %s for payment %s: %s
                    gatewayRefundId: %s
                    failureCode: %s
                    """.formatted(refund.id(), transactionId, refund.status(), refund.gatewayRefundId(), refund.failureCode());
        } catch (RestClientException e) {
            audit("refund_sandbox_payment", args, false, e.getMessage());
            return "Refund request failed: " + e.getMessage();
        }
    }

    @Tool(description = "Fetch the exact runbook document for a known failure code (e.g. card_declined, insufficient_funds, gateway_timeout) with no LLM involved — fast, deterministic lookup.")
    public String getFailureRunbook(
            @ToolParam(description = "The failure code to look up, e.g. card_declined") String failureCode) {
        String args = "failureCode=" + failureCode;
        try {
            RagClient.RunbookDto runbook = ragClient.getRunbook(failureCode);
            audit("get_failure_runbook", args, true, "found");
            return runbook.content();
        } catch (RestClientException e) {
            audit("get_failure_runbook", args, false, e.getMessage());
            return "No runbook found for failure code '" + failureCode + "': " + e.getMessage();
        }
    }

    @Tool(description = "Ask PayFlow's RAG assistant a free-form question, e.g. 'why did payment <id> fail?'. Grounds the answer in both the matching runbook and, if a transaction id is recognized, that transaction's live status.")
    public String askPaymentAssistant(
            @ToolParam(description = "The question to ask") String question,
            @ToolParam(description = "Optional payment id to ground the answer in a specific transaction's live status", required = false) String transactionId) {
        String args = "question=" + question + ", transactionId=" + transactionId;
        try {
            RagClient.AskResponseDto response = ragClient.ask(question, transactionId);
            String sources = response.sources().isEmpty() ? "none" : String.join(", ", response.sources());
            audit("ask_payment_assistant", args, true, "confidence=" + response.confidence());
            return "%s\n\n(sources: %s; confidence: %.2f)".formatted(response.answer(), sources, response.confidence());
        } catch (RestClientException e) {
            audit("ask_payment_assistant", args, false, e.getMessage());
            return "Could not reach the payment assistant: " + e.getMessage();
        }
    }

    private void audit(String toolName, String argsSummary, boolean succeeded, String outcomeSummary) {
        try {
            auditRepository.record(toolName, argsSummary, succeeded, outcomeSummary);
        } catch (Exception e) {
            // The audit trail is a diagnostic nice-to-have, not a safety gate — a database hiccup
            // here must never be the reason a tool call (or its own guardrail refusal) fails.
            log.warn("Failed to record MCP audit entry for tool {}: {}", toolName, e.getMessage());
        }
    }
}
