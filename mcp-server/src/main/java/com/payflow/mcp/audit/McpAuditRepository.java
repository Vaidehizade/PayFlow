package com.payflow.mcp.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Plain JdbcTemplate, not JPA — this service has exactly one small audit table, same reasoning
 * as rag-assistant-service's AssistantFeedbackRepository.
 *
 * Pairs with the "guardrails" differentiator: refundSandboxPayment's test-mode check is only
 * convincing if there's a complete, queryable record of every tool call an AI agent has ever
 * made against this system — not just the one call that happened to get rejected.
 */
@Repository
public class McpAuditRepository {

    private final JdbcTemplate jdbcTemplate;

    public McpAuditRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void record(String toolName, String argsSummary, boolean succeeded, String outcomeSummary) {
        jdbcTemplate.update(
                "INSERT INTO mcp_tool_invocations (id, tool_name, args_summary, succeeded, outcome_summary, created_at) " +
                        "VALUES (?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), toolName, argsSummary, succeeded, outcomeSummary, Timestamp.from(Instant.now()));
    }

    public List<McpInvocationRecord> findRecent(int limit) {
        return jdbcTemplate.query(
                "SELECT tool_name, args_summary, succeeded, outcome_summary, created_at " +
                        "FROM mcp_tool_invocations ORDER BY created_at DESC LIMIT ?",
                (rs, rowNum) -> new McpInvocationRecord(
                        rs.getString("tool_name"),
                        rs.getString("args_summary"),
                        rs.getBoolean("succeeded"),
                        rs.getString("outcome_summary"),
                        rs.getTimestamp("created_at").toInstant().toString()),
                limit);
    }
}
