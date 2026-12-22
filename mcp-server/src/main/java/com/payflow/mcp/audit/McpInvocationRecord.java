package com.payflow.mcp.audit;

public record McpInvocationRecord(String toolName, String argsSummary, boolean succeeded,
                                   String outcomeSummary, String createdAt) {
}
